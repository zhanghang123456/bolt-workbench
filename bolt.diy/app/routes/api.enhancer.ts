import { type ActionFunctionArgs, type LoaderFunctionArgs } from '@remix-run/cloudflare';

const DEFAULT_BACKEND_BASE_URL = 'http://localhost:8080';

type BackendProxyContext = {
  cloudflare?: {
    env?: {
      BOLT_AGENT_BACKEND_URL?: string;
    };
  };
};

function resolveBackendBaseUrl(context?: BackendProxyContext) {
  return (
    context?.cloudflare?.env?.BOLT_AGENT_BACKEND_URL ||
    process.env.BOLT_AGENT_BACKEND_URL ||
    DEFAULT_BACKEND_BASE_URL
  ).replace(/\/+$/, '');
}

function buildBackendEnhancerUrl(request: Request, context?: BackendProxyContext) {
  const requestUrl = new URL(request.url);
  const backendUrl = new URL(`${resolveBackendBaseUrl(context)}/api/enhancer`);
  backendUrl.search = requestUrl.search;
  return backendUrl;
}

function forwardHeaders(request: Request) {
  const headers = new Headers(request.headers);
  headers.delete('host');
  headers.delete('content-length');
  return headers;
}

function methodNotAllowed(request: Request) {
  return new Response(`Method ${request.method} not allowed for /api/enhancer. Use POST instead.`, {
    status: 405,
    headers: {
      Allow: 'POST',
      'Content-Type': 'text/plain; charset=utf-8',
    },
  });
}

/**
 * enhancer 已迁移到后端，这里只保留原路径并原样透传 raw text stream。
 */
export async function loader({ request }: LoaderFunctionArgs) {
  return methodNotAllowed(request);
}

export async function action({ request, context }: ActionFunctionArgs) {
  if (request.method !== 'POST') {
    return methodNotAllowed(request);
  }

  const backendUrl = buildBackendEnhancerUrl(request, context);
  const fetchOptions: RequestInit & { duplex?: 'half' } = {
    method: 'POST',
    headers: forwardHeaders(request),
    redirect: 'follow',
    body: request.body,
    duplex: 'half',
  };

  const response = await fetch(backendUrl, fetchOptions);

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
