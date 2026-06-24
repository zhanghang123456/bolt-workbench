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

function buildBackendWorkspaceUrl(
  request: Request,
  workspaceId: string,
  context?: BackendProxyContext,
  suffix = '',
) {
  const requestUrl = new URL(request.url);
  const backendUrl = new URL(
    `${resolveBackendBaseUrl(context)}/api/workspaces/${encodeURIComponent(workspaceId)}${suffix}`,
  );
  backendUrl.search = requestUrl.search;
  return backendUrl;
}

function forwardHeaders(request: Request) {
  const headers = new Headers(request.headers);
  headers.delete('host');
  headers.delete('content-length');
  return headers;
}

function missingWorkspaceId() {
  return new Response('workspaceId is required', { status: 400 });
}

export async function loader({ request, params, context }: LoaderFunctionArgs) {
  if (!params.workspaceId) {
    return missingWorkspaceId();
  }

  const response = await fetch(buildBackendWorkspaceUrl(request, params.workspaceId, context, getRouteSuffix(request)), {
    method: request.method,
    headers: forwardHeaders(request),
  });

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}

export async function action({ request, params, context }: ActionFunctionArgs) {
  if (!params.workspaceId) {
    return missingWorkspaceId();
  }

  const fetchOptions: RequestInit & { duplex?: 'half' } = {
    method: request.method,
    headers: forwardHeaders(request),
    redirect: 'follow',
  };

  if (!['GET', 'HEAD'].includes(request.method)) {
    fetchOptions.body = request.body;
    fetchOptions.duplex = 'half';
  }

  const response = await fetch(
    buildBackendWorkspaceUrl(request, params.workspaceId, context, getRouteSuffix(request)),
    fetchOptions,
  );

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}

function getRouteSuffix(request: Request) {
  const pathname = new URL(request.url).pathname;
  const match = pathname.match(/^\/api\/workspaces\/[^/]+(?<suffix>\/.*)?$/);
  return match?.groups?.suffix ?? '';
}
