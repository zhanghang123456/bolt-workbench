# Web Error Contract

## Purpose

固定后端 Web 层通用错误契约，避免 transport / binding 类错误被兜底包装成 `500 INTERNAL_ERROR`，并为后续统一 Web 错误契约提供稳定基线。

这份 spec 只沉淀跨接口复用、做错会误导排查的规则；LLM legacy error body 的特殊形态仍见 `05-llm-error-handling.md`。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/infrastructure/web/**`
- `GlobalExceptionHandler`
- Controller 请求进入业务逻辑前的 transport / binding / validation 错误
- 所有声明 JSON request contract 的后端接口

不适用于：

- `/api/llmcall` 非流式 legacy provider error JSON，见 `05-llm-error-handling.md`
- `/api/llmcall` 与 `/api/enhancer` 的 raw stream body 兼容，见 `02-legacy-llm-api-compat.md` 与 `03-webflux-raw-streaming.md`
- 业务错误码到 provider-facing message 的映射

## Authoritative Rules

### Preserve HTTP semantics before 500 fallback

- Transport / binding / validation 类客户端错误不得落入 unknown exception 兜底后返回 `500 INTERNAL_ERROR`。
- `GlobalExceptionHandler` 的 `Exception.class` 兜底只处理真正未分类的服务端异常。
- 新增 controller 或 handler 时，必须先判断错误是否属于已知 4xx contract，再考虑 5xx fallback。

### Unsupported media type

- 请求媒体类型不匹配必须返回 `415 Unsupported Media Type`。
- JSON endpoint 缺少或使用错误的 `Content-Type` 时，不得返回 `500 INTERNAL_ERROR`。
- 通用错误 envelope 至少保持：

```json
{
  "code": "UNSUPPORTED_MEDIA_TYPE",
  "message": "Unsupported media type. Please use Content-Type: application/json.",
  "statusCode": 415,
  "isRetryable": false,
  "details": {
    "exception": "UnsupportedMediaTypeStatusException",
    "expectedContentType": "application/json"
  }
}
```

- 当前 WebFlux 栈至少应覆盖 `UnsupportedMediaTypeStatusException`。

### Trace fields

- 通用错误响应应尽量保留当前请求的 `traceId`，用于和日志关联。
- `traceId` / `requestId` 是排查关联 ID，不等同于完整 tracing span；不得把一次性 traceId 写入 spec 或测试 golden。

## Regression Checks

- 缺失 `Content-Type: application/json` 的 JSON endpoint 请求返回 415，而不是 500。
- 415 响应包含 `UNSUPPORTED_MEDIA_TYPE`、`statusCode=415`、`isRetryable=false` 与 `details.expectedContentType=application/json`。
- 未分类异常仍返回 `500 INTERNAL_ERROR`。
- LLM legacy provider error 不被通用 Web error envelope 覆盖。

## Known Limits

- 本 spec 先固定已确认的 unsupported media type 契约；非法 JSON body、method not allowed、not found 等统一形态后续需要实现时再补充。
