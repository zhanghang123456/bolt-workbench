# WebFlux Raw Streaming

## Purpose

固定本项目在 WebFlux 中输出 raw token stream 的实现方式，避免被默认 message writer 编码成标准 SSE 或 JSON。

## Scope

适用于：

- `PlainTextTokenStreamWriter`
- `RawTokenFluxAdapter`
- 所有返回 raw token stream 的 controller 分支

## Authoritative Rules

- controller 不能直接 `return Flux<String>` 然后配 `produces = MediaType.TEXT_EVENT_STREAM_VALUE`。
- raw stream 统一通过 `ServerHttpResponse.writeWith(Flux<DataBuffer>)` 或 `PlainTextTokenStreamWriter.write(...)` 输出。
- token 必须按原顺序输出。
- 不插入换行。
- 不插入 `data:`。
- 不插入 `event:`。
- 不包 JSON wrapper。

## Required Patterns

### text/event-stream header + raw text body

```java
return plainTextTokenStreamWriter.write(response, tokens, MediaType.TEXT_EVENT_STREAM);
```

### text/plain raw body

```java
return plainTextTokenStreamWriter.write(
    response,
    tokens,
    new MediaType("text", "plain", StandardCharsets.UTF_8)
);
```

### Raw Token Adapter

```java
Flux<DataBuffer> dataBuffers = rawTokenFluxAdapter.adapt(tokens);
```

## Header Rules

- 所有 raw stream：`Cache-Control: no-cache`
- 所有 raw stream：`X-Accel-Buffering: no`
- enhancer：额外 `Connection: keep-alive`
- llmcall streamOutput：`Content-Type: text/plain; charset=utf-8`

## Forbidden Patterns

- `Flux<ServerSentEvent<String>>`
- `Flux<String>` 直接交给 WebFlux 自动 SSE 编码
- 在 token 外包进 `{"text":"..."}` 或 `{"data":"..."}` 之类包装
- 在 token 边界间追加换行作为 framing

## Stream Lifecycle Rules

- response 未 commit / stream 未开始前：可以设置 HTTP status、`Content-Type`，并返回 `text/plain` 错误 body。
- `/api/enhancer` preflight error 必须优先返回 `text/plain` 错误 body；不得把 `5xx` 直接 `setComplete()` 成空 body。
- `/api/llmcall` `streamOutput=true` preflight error 保留 legacy raw stream 兼容：纯文本错误；`5xx` 可为空 body，除非对应接口契约另行收紧。
- response 已 commit / stream 已开始后：不能再改 HTTP 状态。
- response 已 commit / stream 已开始后：不能写 JSON error。
- response 已 commit / stream 已开始后：不能写 SSE error event。
- response 已 commit / stream 已开始后：只能记录日志并终止 token stream。

## Regression Checks

- body 不含 `data:`
- body 不含 `event:`
- body 不含 JSON wrapper
- token 顺序测试存在
- preflight error 与 stream started error 分阶段测试存在
