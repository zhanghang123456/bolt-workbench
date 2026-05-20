import { type ActionFunctionArgs } from '@remix-run/cloudflare';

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

function forwardHeaders(request: Request) {
  const headers = new Headers(request.headers);
  headers.delete('host');
  headers.delete('content-length');

  return headers;
}

/**
 * 代理 ChatRun cancel 请求到 Java 后端，保持前端统一访问 Remix `/api/*`。
 */
export async function action({ request, params, context }: ActionFunctionArgs) {
  const runId = params.runId;

  if (!runId) {
    return Response.json({ error: 'runId is required' }, { status: 400 });
  }

  const backendUrl = new URL(`${resolveBackendBaseUrl(context)}/api/chat/runs/${encodeURIComponent(runId)}/cancel`);
  const response = await fetch(backendUrl, {
    method: request.method,
    headers: forwardHeaders(request),
    redirect: 'follow',
  });

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
