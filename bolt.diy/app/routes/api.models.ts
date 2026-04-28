const DEFAULT_BACKEND_BASE_URL = 'http://localhost:8080';

function resolveBackendBaseUrl(context?: { cloudflare?: { env?: Record<string, string> } }) {
  return (
    context?.cloudflare?.env?.BOLT_AGENT_BACKEND_URL ||
    process.env.BOLT_AGENT_BACKEND_URL ||
    DEFAULT_BACKEND_BASE_URL
  ).replace(/\/+$/, '');
}

function buildBackendModelsUrl(request: Request, provider?: string, context?: { cloudflare?: { env?: Record<string, string> } }) {
  const requestUrl = new URL(request.url);
  const backendUrl = new URL(`${resolveBackendBaseUrl(context)}/api/models${provider ? `/${encodeURIComponent(provider)}` : ''}`);
  backendUrl.search = requestUrl.search;
  return backendUrl;
}

function forwardHeaders(request: Request) {
  const headers = new Headers(request.headers);
  headers.delete('host');
  headers.delete('content-length');
  return headers;
}

export async function loader({
  request,
  params,
  context,
}: {
  request: Request;
  params: { provider?: string };
  context: {
    cloudflare?: {
      env: Record<string, string>;
    };
  };
}): Promise<Response> {
  const backendUrl = buildBackendModelsUrl(request, params.provider, context);
  const response = await fetch(backendUrl, {
    method: request.method,
    headers: forwardHeaders(request),
  });

  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
