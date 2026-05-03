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
  // host / content-length 必须由当前 fetch 重新计算；其余（含 cookie 里的 apiKeys/providers/MODEL_LIST）
  // 原样透传给后端 ChatController，由 RequestContextExtractor 解析。
  headers.delete('host');
  headers.delete('content-length');
  return headers;
}

/**
 * 阶段 2：chat 已迁移到 bolt-agent-backend 的 ChatApplicationService。
 * 这里只保留 Remix route 名以兼容前端 useChat('/api/chat')，请求/响应原样透传，
 * 流式响应由后端 BoltContractStreamSerializer + SseResponseWriter 生成 AI-SDK 行协议帧。
 *
 * 旧实现（select-context / create-summary / stream-text / SwitchableStream / StreamRecoveryManager /
 * MCPService.processToolInvocations）已下沉到后端 modules/chat 与 modules/context；
 * 本文件不再 import 这些，仅作为 thin proxy 存在。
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

  // x-vercel-ai-data-stream / content-type: text/event-stream 等响应头由后端写好，
  // 这里原样回传，确保 useChat / parseDataStream 能识别为 AI-SDK Data Stream 协议。
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers: response.headers,
  });
}
