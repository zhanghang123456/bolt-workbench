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

function buildBackendChatUrl(request: Request, context?: BackendProxyContext) {
  const requestUrl = new URL(request.url);
  const backendUrl = new URL(`${resolveBackendBaseUrl(context)}/api/chat`);
  backendUrl.search = requestUrl.search;
  return backendUrl;
}

function forwardHeaders(request: Request) {
  const headers = new Headers(request.headers);
  // 让当前 fetch 重新计算 host 和 content-length，其余请求头原样转发给后端。
  headers.delete('host');
  headers.delete('content-length');
  return headers;
}

/**
 * 将前端 `/api/chat` 请求代理到后端聊天接口，并原样回传流式响应。
 */
export async function action({ request, context }: ActionFunctionArgs) {
  const backendUrl = buildBackendChatUrl(request, context);
  const fetchOptions: RequestInit & { duplex?: 'half' } = {
    method: request.method,
    headers: forwardHeaders(request),
    redirect: 'follow',
  };

  if (!['GET', 'HEAD'].includes(request.method)) {
    fetchOptions.body = request.body;
    fetchOptions.duplex = 'half';
  }

  const response = await fetch(backendUrl, fetchOptions);

  // 原样回传后端响应头，保持流式协议不被代理层改写。
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
