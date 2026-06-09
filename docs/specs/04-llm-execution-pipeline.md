# LLM Execution Pipeline

## Purpose

固定 `modules/llm` 的 application -> bridge -> policy -> executor 主链路，避免后续阶段在 sync 与 streaming 路径上各自长出一套重复逻辑。

## Scope

适用于：

- `LlmApiMapper`
- `LlmCallApplicationService`
- `EnhancePromptApplicationService`
- 复用 llm application 层的非 HTTP 模块，例如 `modules/context`
- sync / streaming executor
- prompt template 与 policy 装配

## Pipeline Overview

### `/api/llmcall` non-stream

```text
LlmUtilityController
  -> RequestContextExtractor
  -> LlmApiMapper.toExecutionCommand
  -> LlmCallApplicationService.execute
  -> prepareExecution
  -> TokenLimitPolicy + ReasoningModelPolicy
  -> LangChain4jLlmExecutor
  -> LlmApiMapper.toResponseDto
```

### `/api/llmcall` `streamOutput=true`

```text
LlmUtilityController
  -> RequestContextExtractor
  -> LlmApiMapper.toExecutionCommand
  -> LlmCallApplicationService.stream
  -> prepareExecution
  -> LangChain4jStreamingLlmExecutor
  -> PlainTextTokenStreamWriter
```

### `/api/enhancer`

```text
LlmUtilityController
  -> RequestContextExtractor
  -> LlmApiMapper.toPromptEnhancementCommand
  -> EnhancePromptApplicationService.enhance
  -> prepareEnhancement
  -> PromptTemplateApplicationService.render(enhancer.system / enhancer.user)
  -> LangChain4jStreamingLlmExecutor
  -> PlainTextTokenStreamWriter
```

## Authoritative Rules

- `LlmApiMapper` 负责 legacy request -> application command 归一化。
- `LlmCallApplicationService.prepareExecution` 是 sync 与 streaming 共用桥接入口。
- `PreparedExecution` 是 sync / streaming executor 共用输入。
- `prepareExecution` 内必须先完成 runtime preflight，并冻结单次调用使用的 `ProviderRuntimeProfile`。
- 当上游编排除了 token 流还需要 `finishReason` / `usage` / provider metadata 时，统一通过 `LlmCallApplicationService.stream(command, completionConsumer)` 观察 completion 结果；不要为此额外复制一套 streaming executor 或在调用方自己直接碰 LangChain4j callback。
- `/api/chat` typed SSE v2 主链路的结构化事件统一来自 `LlmCallApplicationService.streamPreparedEvents(...) -> LangChain4jStreamingLlmExecutor.executeEvents(...)`；不再保留 provider raw SSE client / normalizer。
- `EnhancePromptApplicationService` 也应复用相同 bridge，而不是单独再做 provider/model/credential 解析。
- `PromptTemplateApplicationService` 负责 enhancer prompt 的最终 system/user 文本渲染。
- 非 HTTP 模块若需要 LLM 能力，应先走 `PromptTemplateApplicationService.render(...)` 生成 prompt，再调用 `LlmCallApplicationService.execute(...)` 或 `prepareExecution(...)`，而不是直接依赖 executor。

## Model Selection Rules

优先级：

```text
request.modelSelection
> request.model + request.provider.name
> BoltContractMessageParser fallback
```

## Options Rules

- `TokenLimitPolicy` 先解析 requested tokens 与 completion limit。
- `ReasoningModelPolicy` 再归一化 `temperature`、`maxTokens` / `maxCompletionTokens`、`toolChoiceNone`。
- executor 接收的是最终 options，不应再硬编码推导。
- LangChain4j model factory / router 从 `ProviderRuntimeProfile` 读取 provider、model、endpoint、credential；上游不再传 `ProviderCredentialContext` 给 executor。

## Forbidden Patterns

- sync executor 与 streaming executor 各自重复做 provider/model lookup
- controller 自己拼 LangChain4j messages
- enhancer 在 controller 或 service 方法体里硬编码长 prompt
- 在短链路里直接解析 cookie / header / apiKey / baseUrl
- 为了拿 streaming completion metadata，在 chat / context / 其他消费方里重新包装一套 `StreamingChatResponseHandler`
- `modules/context`、后续 chat 编排或其他消费方直接依赖 `LangChain4jLlmExecutor` / `LangChain4jStreamingLlmExecutor`
- 为 chat 主链路保留 raw SSE / normalizer / 同步 native-tool fallback 旁路

## Minimal Example

```java
LlmCallApplicationService.PreparedExecution prepared = llmCallApplicationService.prepareExecution(command);
LlmExecutionResult result = llmCallApplicationService.execute(command);
Flux<String> tokens = llmCallApplicationService.stream(command);
Flux<String> tokensWithCompletion = llmCallApplicationService.stream(command, completion -> {
    // finishReason / usage / providerMetadata
});
```

## Regression Checks

- `prepareExecution` / `prepareEnhancement` 共用 bridge 的测试存在
- sync executor 只吃 prepared object
- streaming executor 只吃 prepared object
- 当使用 completion callback 时，token 流与 completion metadata 都来自同一次 `PreparedExecution`
- `streamPreparedEvents(...)` 直接产出 `TEXT_DELTA` / `REASONING_DELTA` / `TOOL_CALL_*` / `USAGE` / `FINISH`
