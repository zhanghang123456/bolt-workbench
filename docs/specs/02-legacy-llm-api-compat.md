# Legacy LLM API Compatibility

## Purpose

固定当前仓库对 legacy `/api/llmcall` 与 `/api/enhancer` 的兼容契约，避免后续阶段误把兼容接口改成“更合理但不兼容”的形式。

## Scope

适用于：

- `POST /api/llmcall`
- `POST /api/enhancer`
- 相关 DTO、mapper、controller、error handling、streaming transport

## `/api/llmcall` Non-Stream Contract

### Request

最小兼容请求：

```json
{
  "system": "...",
  "message": "...",
  "model": "...",
  "provider": { "name": "OpenAI" }
}
```

### Response

必须保留顶层 `text`：

```json
{
  "text": "...",
  "finishReason": "...",
  "usage": {
    "inputTokens": 1,
    "outputTokens": 2,
    "totalTokens": 3
  },
  "providerMetadata": {},
  "metadata": {}
}
```

兼容底线：

```json
{
  "text": "..."
}
```

### Rules

- 不能把 `text` 下沉到 `data.text` 或其他嵌套结构。
- `streamOutput` 缺省视为 `false`。
- `system` 可以为空，`message` 不能为空。
- JSON request 必须显式发送 `Content-Type: application/json`；不能只依赖 `JSON.stringify(body)`。
- 当前端持有 provider credential 时，`/api/llmcall` 必须像 `/api/chat` 一样透传 `apiKeys`，不得假设 cookie/env 一定兜底。
- 后端核心链路只应依赖 `provider.name` 识别 provider，不应依赖完整 frontend provider metadata（例如 `getApiKeyLink`、`staticModels`）。

## `/api/llmcall` `streamOutput=true` Contract

### Response

Header：

```http
Content-Type: text/plain; charset=utf-8
Cache-Control: no-cache
```

Body：

```text
raw token text only
```

### Forbidden Output

- `data:`
- `event:`
- JSON wrapper
- SSE framing

## `/api/enhancer` Contract

### Request

最小兼容请求：

```json
{
  "message": "...",
  "model": "...",
  "provider": { "name": "OpenAI" },
  "apiKeys": {}
}
```

### Response

Header：

```http
Content-Type: text/event-stream
Connection: keep-alive
Cache-Control: no-cache
```

Body：

```text
raw token text only
```

### Key Decision

`/api/enhancer` 的 header 兼容 legacy `text/event-stream`，但 **payload 不是标准 SSE**。前端按 `ReadableStream + TextDecoder` 直接拼接 chunk，不解析 `data:`。

### Request Rules

- JSON request 必须显式发送 `Content-Type: application/json`。
- 当前端持有 provider credential 时，必须透传 `apiKeys`，保持与 `/api/chat` 的 credential 来源一致。

## Frontend-Driven Compatibility Points

- `selectStarterTemplate.ts` 依赖 `response.json().text`。
- `usePromptEnhancer.ts` 依赖 raw chunk，不能出现 `data:` / `event:` / JSON wrapper。

## Error Shape Summary

- `/api/llmcall` 非流式：legacy JSON error。
- `/api/llmcall` 流式 preflight：纯文本错误；`5xx` 可保留 legacy 空 body。
- `/api/enhancer` preflight：`text/plain; charset=utf-8` 错误 body，包括 `5xx`。
- 两个流式接口 response commit / 开始写 body 后都不能再改 HTTP status，也不能再写 JSON/SSE error；只能记录日志并终止流。

## Regression Checks

- llmcall non-stream 顶层 `text` 测试存在。
- llmcall streamOutput `text/plain` raw body 测试存在。
- enhancer `text/event-stream` header + raw text body 测试存在。
- enhancer preflight `5xx` 返回 `text/plain` 错误 body，不返回空 body。
- llmcall/enhancer 前端请求包含 `Content-Type: application/json`。
- request body credential 路径下，llmcall/enhancer 透传 `apiKeys` 后可被后端 credential resolver 解析。
