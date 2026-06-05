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
 * observation 回传继续保持 Remix `/api/*` 薄代理，真正幂等与步进语义仍由 Java 后端负责。
 */
export async function action({ request, params, context }: ActionFunctionArgs) {
  const runId = params.runId;

  if (!runId) {
    return Response.json({ error: 'runId is required' }, { status: 400 });
  }

  const backendUrl = new URL(
    `${resolveBackendBaseUrl(context)}/api/chat/runs/${encodeURIComponent(runId)}/observations`,
  );
  const response = await fetch(backendUrl, {
    method: request.method,
    headers: forwardHeaders(request),
    body: request.body,
    duplex: 'half',
    redirect: 'follow',
  });

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
