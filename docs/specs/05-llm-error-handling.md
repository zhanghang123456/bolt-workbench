# LLM Error Handling

## Purpose

固定 llm 兼容接口的错误形态与映射优先级，避免 `GlobalExceptionHandler` 的通用 `ApiErrorDto` 误覆盖 legacy contract。

## Scope

适用于：

- `/api/llmcall` 非流式 JSON
- `/api/llmcall` streamOutput preflight
- `/api/enhancer` preflight
- `LlmExceptionMapper`

## `/api/llmcall` Legacy JSON Error

### Required Shape

```json
{
  "error": true,
  "message": "...",
  "statusCode": 400,
  "isRetryable": false,
  "provider": "OpenAI",
  "metadata": {
    "traceId": "...",
    "requestId": "..."
  }
}
```

### Rules

- 不能退化成仅有 `code/message/traceId` 的通用 JSON。
- `isRetryable` 字段名必须保持不变。
- `provider` 缺失时回退为 `"unknown"`。

## Mapping Rules

| Scenario | HTTP | Message | isRetryable |
|---|---:|---|---:|
| missing model | 400 | `Invalid or missing model` | false |
| missing provider | 400 | `Invalid or missing provider` | false |
| model not found | 400 | `Model not found` | false |
| provider not found / unsupported provider | 400 | `Provider not found` | false |
| invalid or missing API key | 401 | `Invalid or missing API key` | false |
| token limit | 400 | `Token limit error: ...` | false |
| provider rate limit | 429 | provider message | true |
| provider timeout | 504 | provider message | true |
| provider unavailable | 502 | provider message | true |
| unknown internal | 500 | `An unexpected error occurred` | true |

## Streaming Preflight Error Rules

### `/api/llmcall` streamOutput

- preflight：纯文本错误；`5xx` 可保留 legacy 空 body
- started：只日志 + terminate

### `/api/enhancer`

- preflight：`text/plain; charset=utf-8` 错误 body，包括 `5xx`
- started：只日志 + terminate
- preflight 与 started 以 response commit 为边界；commit 前不得套用 started 后的空 body / 只终止策略

## Required Pattern

- `/api/llmcall` non-stream 在 controller 本地 try/catch 后走 `LlmExceptionMapper`
- 其他非 LLM 模块异常仍走 `GlobalExceptionHandler`

## Forbidden Patterns

- `/api/llmcall` non-stream 直接漏到 `GlobalExceptionHandler`
- started 后向 stream 写 JSON error
- started 后向 stream 写 SSE error event

## Regression Checks

- llmcall API key 错误返回 legacy JSON
- llmcall token limit 错误返回 legacy JSON
- enhancer preflight `5xx` 返回 text/plain 错误 body，不返回 token stream，也不返回空 body
- llmcall stream preflight 错误不返回 JSON wrapper
