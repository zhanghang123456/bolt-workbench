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

function buildBackendStarterTemplateUrl(request: Request, context?: BackendProxyContext) {
  const requestUrl = new URL(request.url);
  const backendUrl = new URL(`${resolveBackendBaseUrl(context)}/api/starter-templates/select`);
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
  return new Response(`Method ${request.method} not allowed for /api/starter-templates/select. Use POST instead.`, {
    status: 405,
    headers: {
      Allow: 'POST',
      'Content-Type': 'text/plain; charset=utf-8',
    },
  });
}

/**
 * starter template 新接口继续保持 Remix 薄代理，只负责把结构化请求透传到后端专用 controller。
 */
export async function loader({ request }: LoaderFunctionArgs) {
  return methodNotAllowed(request);
}

export async function action({ request, context }: ActionFunctionArgs) {
  if (request.method !== 'POST') {
    return methodNotAllowed(request);
  }

  const backendUrl = buildBackendStarterTemplateUrl(request, context);
  const response = await fetch(backendUrl, {
    method: 'POST',
    headers: forwardHeaders(request),
    redirect: 'follow',
    body: request.body,
    duplex: 'half',
  } as RequestInit & { duplex: 'half' });

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
