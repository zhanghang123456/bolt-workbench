import { json, type LoaderFunctionArgs } from '@remix-run/cloudflare';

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

function toToolRpcWebSocketUrl(backendBaseUrl: string) {
  const backendUrl = new URL(backendBaseUrl);
  backendUrl.protocol = backendUrl.protocol === 'https:' ? 'wss:' : 'ws:';
  backendUrl.pathname = `${backendUrl.pathname.replace(/\/+$/, '')}/api/chat/tool-rpc`;
  backendUrl.search = '';
  backendUrl.hash = '';
  return backendUrl.toString();
}

export async function loader({ context }: LoaderFunctionArgs) {
  const backendBaseUrl = resolveBackendBaseUrl(context as BackendProxyContext);
  return json({
    backendBaseUrl,
    toolRpcUrl: toToolRpcWebSocketUrl(backendBaseUrl),
  });
}
