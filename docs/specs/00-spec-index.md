# Spec Index

## Purpose

集中维护本仓库中**项目独有、跨阶段复用、或做错代价高**的信息。

这些 spec 不重复解释通用工程常识，也不复述源码实现细节；只记录后续任务中不能靠默认经验猜的约束、契约、决策与回归检查点。

## Reading Rule

1. 先读本索引。
2. 按任务类型只读必要 spec，不要默认全读。
3. 若 spec 已能回答问题，不要回头大范围重复扫源码。
4. 若实现与 spec 不一致，先确认是代码偏离、spec 过期，还是新决策产生。

## Specs

| Spec | Purpose | Read When | Minimum Regression Checks |
|---|---|---|---|
| [01-llm-module-boundary.md](./01-llm-module-boundary.md) | `modules/llm` 的分层、边界、依赖方向和禁止事项 | 改 `modules/llm`、`modules/model` 交界处；新增 LLM 相关能力 | 无反向依赖；无 provider adapter 复制；不直接解析 cookie |
| [02-legacy-llm-api-compat.md](./02-legacy-llm-api-compat.md) | `/api/llmcall` 与 `/api/enhancer` 的 legacy 兼容契约 | 改 controller / DTO / response / stream 兼容行为 | 顶层 `text`；enhancer raw text；llmcall `streamOutput=true` raw `text/plain` |
| [03-webflux-raw-streaming.md](./03-webflux-raw-streaming.md) | WebFlux raw stream 的固定写法与禁忌 | 改 raw stream writer、controller streaming、body framing | body 不含 `data:` / `event:` / JSON wrapper |
| [04-llm-execution-pipeline.md](./04-llm-execution-pipeline.md) | `PreparedExecution`、bridge、sync/streaming executor 的主链路 | 改 application / executor / prompt / policy 装配 | sync 与 streaming 共用 bridge；controller 不直接碰 LangChain4j |
| [05-llm-error-handling.md](./05-llm-error-handling.md) | llm 非流式与流式接口的错误映射规则 | 改 controller error handling、legacy error JSON、preflight error | `/api/llmcall` legacy JSON error；enhancer preflight text body；started 后只日志终止 |
| [06-langchain4j-project-usage.md](./06-langchain4j-project-usage.md) | 当前项目确认采用的 LangChain4j 接法 | 改 LangChain4j message mapper / response mapper / executor | `ChatRequest` / `ChatResponse` / `StreamingChatResponseHandler` 用法不跑偏 |
| [07-context-preparation-contract.md](./07-context-preparation-contract.md) | `modules/context` 对 1.5 及后续阶段暴露的统一入口、annotation、progress、buffer、snapshot、query replay 与降级契约 | 改 `modules/context`、接入 `ContextPreparationApplicationService`、修改 context annotation / buffer / progress / snapshot / replay query | disabled result 语义清晰；`chatSummary` / `codeContext` 字段不变；buffer 仍是 relative-path boltArtifact；snapshot 默认不落全文；query replay 不返回文件正文 |
| [08-persistence-repository-boundary.md](./08-persistence-repository-boundary.md) | MyBatis-Flex 持久化边界、业务 JSON 转换边界、共享持久化支撑与 reactive offload 规则 | 改 `infrastructure/persistence`、新增 DB-backed repository、把持久化接入 chat/context/llm/model | application 不直依赖 mapper；domain 无持久化注解；repository 不拼业务 JSON；阻塞 repo 调用不落在事件循环 |
| [09-runtime-cache-and-run-state.md](./09-runtime-cache-and-run-state.md) | Redis 动态模型缓存、ChatRun lock/cancellation 与降级约束 | 改 `modules/model/infrastructure/cache`、`modules/chat/**/state`、`infrastructure/cache` | key 形态稳定；无明文 credential；Redis 故障可降级 |
| [10-chat-api-persistence-contract.md](./10-chat-api-persistence-contract.md) | `/api/chat` legacy SSE 兼容、ChatRun/Conversation/Message/Usage/primary ContextSnapshot 事实链路与终态事务 | 改 `modules/chat`、`/api/chat`、chat persistence orchestration、chat run lifecycle、context snapshot 关联、continuation/cancellation | 旧请求不传 conversationId；SSE/progress/annotation/usage/chatRun metadata；run/message/usage/snapshot 无孤儿事实；终态不可逆 |
| [11-prompt-versioning-contract.md](./11-prompt-versioning-contract.md) | Prompt 版本化的 resolution、render、snapshot、cache、publication、低风险链路与 Chat 主 Prompt 后端 registry 契约 | 改 `modules/llm/**/prompt`、Prompt 管理 API、Prompt cache、低风险链路 Prompt 接入、Chat 主 Prompt 接入 | DB normal path；server fallback；snapshot 脱敏；cache invalidation；admin API feature gate；rollback 不删历史 version |
| [12-web-error-contract.md](./12-web-error-contract.md) | Web 层通用错误 envelope、transport/binding 错误状态码与 trace 关联基线 | 改 `infrastructure/web`、`GlobalExceptionHandler`、Controller transport/binding/validation 错误处理 | transport 错误不落 500；unsupported media type 返回 415；保留 traceId；不覆盖 LLM legacy error |
| [13-exception-handling-contract.md](./13-exception-handling-contract.md) | 后端可预期业务/输入错误、`BizException`、`BizGuards` 与 nullable details 的表达规则 | 改应用层/controller preflight 请求校验、业务错误、异常 details 构造 | 可预期错误走明确错误码；nullable details 不用 `Map.of`；未知 bug 不被映射成 400 |
| [14-model-runtime-capability-contract.md](./14-model-runtime-capability-contract.md) | 模型能力目录、Provider Profile、credential 编排、runtime profile 消费与 `/api/models` additive 扩展规则 | 改 `modules/model`；改 LLM/Context/Chat 的 provider/model/credential/runtime 接入；改 LangChain4j factory router；改 `/api/models` 能力输出 | runtime resolver 是唯一入口；`UNKNOWN` 语义保留；legacy models API 不破坏；stream metadata 无明文 credential |

## What Belongs In Specs

- 项目独有约束
- 跨阶段复用的稳定决策
- 兼容契约
- 容易误判的第三方库用法
- 做错代价高的 transport / serialization / error shape 规则

## What Usually Does Not Belong In Specs

- 通用工程常识，例如 Java / Spring / Lombok 常识
- 单纯复述代码
- 只在少数任务中出现且不会复用的信息
- 没有冻结的不确定猜测

## Open Questions Handling

若存在未冻结事项，单独放进对应 spec 的 `Open Questions` 或 `Known Limits`，不要混进 `Authoritative Rules`。
