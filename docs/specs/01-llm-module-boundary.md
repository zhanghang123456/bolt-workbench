# LLM Module Boundary

## Purpose

固定 `modules/llm` 与现有 `modules/model` 的职责边界，避免后续阶段重复造轮子或引入反向依赖。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/modules/llm/**`
- 与 `modules/model`、WebFlux LLM endpoint、LangChain4j 调用装配相关的任务

不适用于：

- `/api/chat` 主链路迁移
- RAG / MCP / tool execution / artifact-action protocol

## Authoritative Rules

- `modules/llm -> modules/model` 是单向依赖。
- `modules/llm` 复用 `modules/model` 的 provider registry、model catalog、provider settings、`ProviderRuntimeResolutionService`、LangChain4j model factory router。
- `modules/llm` 内可以新增 endpoint、prompt template、policy、executor、raw writer，但不能复制 `modules/model` 的 provider adapter 或 credential resolver。
- `modules/llm` 的 controller 必须通过 `RequestContextExtractor` 注入真实 `RequestContext`，不能信任请求体 metadata 作为真实上下文。
- `sync executor` 与 `streaming executor` 统一复用 `LlmCallApplicationService.PreparedExecution`。
- 当 prompt 模板存在 DB-backed 实现时，业务层仍只能依赖 `PromptTemplateRepository` / `PromptTemplateApplicationService`；数据库仓储必须置于组合仓储后，并保留内存 fallback。

## Required Patterns

- provider/model/credential bridge 统一走：

```text
LlmApiMapper
  -> LlmCallApplicationService.prepareExecution / resolveBridge
  -> modules/model runtime services + factory router
  -> sync / streaming executor
```

- prompt 文本统一走 `PromptTemplateApplicationService`。
- prompt 存储统一走 `PromptTemplateRepository` 抽象；DB 优先与内存回退由基础设施层组合仓储处理。
- policy 统一走 `TokenLimitPolicy` 与 `ReasoningModelPolicy`。

## Forbidden Patterns

- 在 `modules/llm` 中 new 具体 provider adapter。
- 在 `modules/llm` 中复制 `CookieCredentialResolver`、`HeaderCredentialResolver` 等解析逻辑。
- 在 `modules/llm` 中直接拼 provider/baseUrl/apiKey 或绕过 `ProviderRuntimeResolutionService`。
- controller 直接调用 LangChain4j。
- 在 controller 中硬编码 enhancer prompt 或 reasoning policy。
- 在 application service 或 controller 中直接注入 `MyBatisPromptTemplateRepository`。
- 在 executor 中重新做 provider/model 查找或 request context 解析。

## Reusable Building Blocks

- `LlmCallApplicationService`
- `EnhancePromptApplicationService`
- `PromptTemplateApplicationService`
- `CompositePromptTemplateRepository`
- `TokenLimitPolicy`
- `ReasoningModelPolicy`
- `LangChain4jLlmExecutor`
- `LangChain4jStreamingLlmExecutor`
- `PlainTextTokenStreamWriter`

## Known Limits

- `/api/chat` 尚未迁移到 `modules/llm`。
- 还没有 chat memory、RAG、MCP tool execution、artifact-action stream protocol。

## Regression Checks

- `modules/llm` 没有反向依赖 `modules/model` 以外的 model 基础设施复制件。
- 没有直接解析 cookie 字符串。
- controller 不直接构造 LangChain4j request。
- prompt fallback 测试仍覆盖“DB 命中 / DB 缺失 / DB 异常”三路径。
