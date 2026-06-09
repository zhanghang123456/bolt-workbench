# LangChain4j Project Usage

## Purpose

记录本项目已核对并选定的 LangChain4j 使用方式。不是通用 LangChain4j 教程，只覆盖当前仓库真实采用的接法。

## Scope

适用于：

- `LangChain4jMessageMapper`
- `LangChain4jResponseMapper`
- `LangChain4jLlmExecutor`
- `LangChain4jStreamingLlmExecutor`

## Confirmed API Surface

- `ChatModel.chat(ChatRequest)` -> `ChatResponse`
- `ChatResponse.aiMessage().text()`
- `ChatResponse.aiMessage().thinking()`
- `ChatResponse.aiMessage().toolExecutionRequests()`
- `ChatResponse.finishReason()`
- `ChatResponse.tokenUsage()`
- `StreamingChatModel.chat(ChatRequest, StreamingChatResponseHandler)`
- `StreamingChatResponseHandler.onPartialResponse(String)`
- `StreamingChatResponseHandler.onPartialThinking(PartialThinking)`
- `StreamingChatResponseHandler.onPartialToolCall(PartialToolCall)`
- `StreamingChatResponseHandler.onCompleteToolCall(CompleteToolCall)`
- `StreamingChatResponseHandler.onCompleteResponse(ChatResponse)`
- `StreamingChatResponseHandler.onError(Throwable)`

## Message Construction Rules

- system prompt -> `SystemMessage.from(...)`
- user prompt -> `UserMessage.from(...)`
- assistant 纯文本消息 -> `AiMessage.from(...)`
- assistant tool-call message -> `AiMessage.builder().text(...).toolExecutionRequests(...)`
- tool result message -> `ToolExecutionResultMessage.builder().id(toolCallId).toolName(...).text(...)`

## Request Construction Rules

### Non-reasoning

使用通用 `ChatRequest` 顶层参数：

```java
ChatRequest.builder()
    .messages(messages)
    .temperature(options.getTemperature())
    .toolChoice(ToolChoice.NONE)
    .maxOutputTokens(options.getMaxTokens())
    .build();
```

### Reasoning

当前项目对 `OpenAI / OpenRouter / LMStudio / OpenAILike` 走 provider-specific parameters：

```java
OpenAiChatRequestParameters.builder()
    .temperature(options.getTemperature())
    .toolChoice(ToolChoice.NONE)
    .maxCompletionTokens(options.getMaxCompletionTokens())
    .build();
```

再挂到 `ChatRequest.builder().parameters(...)`。

## Response Mapping Rules

- 主字段永远是 `text`
- `thinking` 与完整 tool call 列表允许为空，但若 provider 返回则必须保留在领域结果
- `finishReason` 允许为 null，但若有必须映射
- `usage` 允许为 null
- `providerMetadata` 当前只保留最小必要信息，如 `id`、`modelName`

## Streaming Bridge Rules

- `PreparedExecution` 中已经准备好 `StreamingChatModel`
- executor 只负责：
  - `messageMapper.toRequest(...)`
  - `streamingChatModel.chat(...)`
  - token 流接口：`onPartialResponse` -> `Flux<String>`
  - 结构化事件接口：`onPartialResponse` / `onPartialThinking` / `onPartialToolCall` / `onCompleteToolCall` -> `Flux<LlmStreamEvent>`
  - `onCompleteResponse` -> `LangChain4jResponseMapper.toDomain(...)`
  - 将 completion 结果通过上游提供的 callback 交还 application 层
- token 流接口仍保持 `Flux<String>`，不要因为补充 completion metadata 或 tool-result 续步而把 LangChain4j 第三方类型直接暴露给上游。

## Forbidden Patterns

- executor 内重新解析 request context / api key / provider
- 直接依赖某个 provider adapter 的自定义类型
- 把 LangChain4j 第三方类型泄漏到 API DTO
- 为了拿 `finishReason` / `usage`，让 chat 编排层自己 new `StreamingChatResponseHandler`

## Open Questions

- 若未来引入更多 OpenAI-compatible provider，reasoning parameter routing 需要统一抽到 provider alias / capability 层。

## Regression Checks

- reasoning 用 `maxCompletionTokens`
- non-reasoning 用 `maxOutputTokens`
- tokenUsage 可空测试存在
- streaming callback 顺序与 complete/error 测试存在
- streaming completion callback 能拿到 `finishReason` 与 `usage`
- streaming event 路径能拿到 reasoning delta、partial tool call、complete tool call
