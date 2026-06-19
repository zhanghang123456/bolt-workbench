# Chat API Persistence Contract

## Purpose

固定 `/api/chat` typed SSE v2 主路径、显式 legacy 隔离、ChatRun/Conversation/Message/Usage 事实链路、异常终态与 continuation 的跨阶段稳定契约。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/modules/chat/**`
- `/api/chat` request / response / stream event 兼容行为
- ChatRun / Conversation / ChatMessage / ChatRunUsage 事实链路
- Chat persistence orchestration begin / complete / fail / cancel / timeout
- Chat 主链路接入 usage、run state、continuation 的任务

不适用于：

- `/api/llmcall` 与 `/api/enhancer`，见 `02-legacy-llm-api-compat.md`
- Context 模块内部 selection / annotation / snapshot 规则，见 `07-context-preparation-contract.md`
- 通用 MyBatis-Flex repository 边界，见 `08-persistence-repository-boundary.md`
- Redis key 与运行态降级通用规则，见 `09-runtime-cache-and-run-state.md`
- artifact/action 独立表、完整会话列表 API、RAG 或前端展示策略

## Authoritative Rules

### Request compatibility

- `/api/chat` 必须兼容请求不传 `conversationId`；不应要求前端把 `conversationId` 改成必填。
- `conversationId` 只能是可选增强字段：
  - 未传：后端创建新 Conversation。
  - 已传：后端追加到已有 Conversation，并创建新的 ChatRun。
- 请求中的历史 `messages` 不应每次全量重复入库；默认只保存本次最后一条 user message。
- Cookie credential 兼容必须保留，但不得把明文 API key 或完整 Cookie 写入 PostgreSQL metadata。

### `/api/chat` typed SSE v2 stream compatibility

- `/api/chat` 响应仍是 SSE，不得改成普通 JSON。
- `/api/chat` 是 typed SSE v2 默认主路径；旧 AI SDK data stream 只能保留在显式非主路径 `/api/chat/legacy`。
- v2 主路径响应头至少保持：

```http
Content-Type: text/event-stream; charset=utf-8
Connection: keep-alive
Cache-Control: no-cache, no-transform
X-Accel-Buffering: no
X-Bolt-Chat-Stream: v2
```

- v2 主路径不得输出 legacy `x-vercel-ai-data-stream: v1` header，也不得输出 `0:` / `2:` / `8:` / `d:` legacy 前缀行。
- v2 frame 必须使用 `event: <type>` + `data: <json>` + 空行；`data.protocolVersion` 固定为 `2`。
- v2 主路径至少覆盖 `run.started`、`message.delta`、`message.completed`、`run.completed`、`run.failed`；`project.action.*` 如继续发出，只能作为 additive 事件。
- `project.action.file.opened` / `project.action.file.delta` / `project.action.file.closed` 如继续发出，文件路径契约固定为 `normalizedFilePath`；前端、运行态摘要、fixture 与测试不得再依赖 `path` / `filePath` 别名。
- 若启用 ReAct step additive 事件，只允许输出 `agent.step.started`、`agent.step.waiting_observation`、`agent.step.observed`、`agent.step.completed`，且 `stepStatus` 只能取 `CREATED`、`WAITING_FOR_OBSERVATION`、`COMPLETED`、`FAILED`。
- 前端不得再通过 `project.action.*` 驱动 `WorkbenchStore -> ActionRunner` 文件写入、shell 执行或其他副作用；真实执行结果只认 Tool RPC 主链。
- `/api/chat` build/native 主路径只消费 LangChain4j streaming 结构化事件；provider raw SSE / 自定义 normalizer 不再是主链路组成部分。
- native ProjectAction 启用时，provider 请求体需要携带 `tools`；`tool_calls[].function.arguments` 只进入后端 accumulator / tool-result 续步装配，不进入前端事件。
- build/native 模式的 active tools 集合只包含：
  - `project_write_file`
  - `project_run_command`
- `project_write_file` 参数当前固定包含 `filePath`、`content`；整文件写入/替换语义由工具名本身表达。
- 显式 `/api/chat/legacy` 可继续保留旧响应头与 AI SDK data stream body，用于隔离兼容；不得作为 `/api/chat` 的长期回退路径。
- Context progress / `chatRun` metadata 等旧 annotation 语义如需继续兼容，应以 v2 安全事件或 additive metadata 表达；不得要求旧前端必须消费 `chatRun`。

### ChatRun lifecycle

- 一个 `/api/chat` 请求默认对应一个 ChatRun；continuation segment 不单独创建新的 Conversation 或 ChatRun。
- `agent_chat_run.mode` 已废弃，不再作为 ChatRun 事实字段，也不得在代码、数据库或文档中重新引入。
- Context 模块可以引用 `ChatRunId` / `ChatConversationId` / `ChatMessageId` 值对象，但不得调用 Chat 应用服务，也不得直接变更 ChatRun 状态。
- ChatRun 状态集合固定为：
  - `CREATED`
  - `CONTEXT_PREPARING`
  - `CONTEXT_PREPARED`
  - `STREAMING`
  - `COMPLETING`
  - `COMPLETED`
  - `FAILED`
  - `CANCELLING`
  - `CANCELLED`
  - `TIMEOUT`
- 终态固定为：`COMPLETED`、`FAILED`、`CANCELLED`、`TIMEOUT`。
- 终态不可逆：已完成、失败、取消、超时的 run 不得被后续路径改写成另一个终态。
- `requestMessageId` 必须在 begin 阶段写入；`assistantMessageId` 可在完成或 partial 保存前为空。

### Persistence transaction boundaries

- begin 事务固定负责：
  1. resolve/create conversation
  2. save user message
  3. create chat run
- complete 事务固定负责：
  1. save assistant message
  2. save usage summary
  3. mark run completed
  4. touch conversation
- fail/cancel/timeout 事务固定负责：
  1. optional save partial assistant message
  2. mark run failed/cancelled/timeout
  3. touch conversation
- MyBatis/JDBC 阻塞调用不得落在 token event loop；遵守 `08-persistence-repository-boundary.md` 的 offload 规则。

### Message and usage facts

- Conversation 内消息排序必须依赖 `sequenceNo`，不能只依赖 `createdAt`。
- assistant message 保存完整模型输出文本，包括 `<boltArtifact>` / `<boltAction>` 内容；2.2 不拆 artifact/action 独立表。
- 每个 run 最多一条 usage 汇总记录。
- usage 汇总来自主回答、summary、context selection 的累计值；不得逐 token 入库。
- 失败、取消或超时时，如果已产生 assistant buffer，可保存 partial assistant message；metadata 至少包含：

```json
{
  "partial": true,
  "reason": "FAILED | CANCELLED | TIMEOUT"
}
```

### Cancellation and runtime state

- PostgreSQL 中的 ChatRun 是事实状态来源；Redis 只保存短期运行态。
- run lock 在 success / failed / cancelled / timeout / unexpected error 路径都必须尽力释放。
- cancellation 只能影响运行中请求，不得把长期事实状态只保存在 Redis。
- streaming cancellation 轮询应顺序 offload，并收敛成单次终止信号；不要用可堆积的并发 interval 错误流表示取消。
- Redis 不可用时，不得导致已创建 PostgreSQL run 永远无法进入终态。

### Continuation and Tool RPC

- 当主模型返回 `finishReason=length` 时，不得过早输出 final usage / done 并标记 completed。
- 应按 continuation 策略继续生成，直到非 length 或达到最大 segment 限制。
- continuation 续写必须复用同一 ChatRun，并累计 usage。
- continuation 续写段不得重新调用 `ContextPreparationApplicationService`；复用第一次 context preparation 产物。
- build/native 模式下，当主模型返回 `finishReason=tool_calls` 时，不得直接等价为业务完成。
- native build 的唯一闭环语义是“assistant(tool calls) -> WebSocket `/api/chat/tool-rpc` 下发 `tool/execute` -> 前端真实执行 -> JSON-RPC `result/error` -> 后端按整批 Tool RPC final result 续步或收口”；不得再以 manifest gate、required files gate 或旧 HTTP `POST /api/chat/runs/{runId}/tool-results` 判定 `run.completed`。
- `project.action.*` 事件不得作为 Tool RPC 失败时的前端 fallback 执行链路；最多用于加性展示或调试观测。
- `POST /api/chat/runs/{runId}/tool-results` 在目标态只允许返回 disabled；不得再写入 tool result、不得再推进任何 run，也不得作为 fallback。
- step state 必须保存 assistant tool-call message、expected `toolCallId` 集合与 `finalCommandIds`；`commandId` 是 Tool RPC 主闭环、日志与去重判定的唯一主关联键，不再使用 `submissionId` 推进主闭环。
- ReAct 续轮进入 LLM 前必须使用 model-facing tool history 压缩：原始 run state / UI 保留完整最新工具参数与结果，`LlmPrompt` 中较早工具历史的 `project_write_file.content`、长 stdout/stderr 与早期工具历史只保留结构化摘要；最近一组 tool call/result 保持 provider tool-calling 配对且保留原始 `project_write_file.content`。
- validator 拒绝时直接生成同一 `toolCallId` 的 synthetic tool result，并在后端立即续步；不进入等待前端回传。
- 未显式传入正数 `maxLlmSteps` 时，ReAct 主路径默认最多执行 50 个 LLM step；前端默认不再发送该参数，默认值由后端统一控制。

### Tool RPC observability and persistence boundary

- 后端 Tool RPC 关键日志至少覆盖：
  - `executor.ready`
  - `executor.disconnected`
  - `tool.command.created`
  - `tool.command.dispatched`
  - `tool.command.timeout`
  - `tool.command.cancelled`
  - `tool.result.received`
  - `tool.result.accepted`
  - `tool.result.duplicate`
  - `tool.result.late`
  - `tool.result.rejected`
  - `tool.step.batch_completed`
  - `tool.step.resume`
- 上述日志必须携带 `commandId`；若事件天然对应多条命令（如 step batch），至少输出 `commandIds` 集合。
- `tool.result.duplicate` 与 `tool.result.late` 日志级别固定为 `WARN`；`tool.result.rejected` 固定为 `ERROR`；不得降到 `INFO/DEBUG`。
- 当前后端以 WebSocket 断连和命令超时作为 executor 失联观测事实；未单独维护 heartbeat-only 持久化事实。
- `project_write_file.content` 只允许保留在运行态和最近工具历史窗口，不得进入长期持久化 metadata。
- `project_run_command` 的 stdout/stderr 只允许保留 tail/摘要进入运行态 tool result；长期持久化不得保存完整 stdout/stderr。
- assistant message / run metadata 持久化只允许保存 tool 安全摘要，例如 `filePaths`、`contentHashes`、`validationCodes`、`toolSchemaHash`；不得保存完整工具参数、完整文件内容或完整命令输出。

## Required Regression Checks

- 旧请求不传 `conversationId` 仍能流式响应，并创建 conversation/user message/run。
- 新请求传 `conversationId` 时追加 user message、新建 run，不新建 conversation。
- `/api/chat` 默认返回 typed SSE v2 headers/body，不含 legacy data stream header 或 legacy 前缀行。
- raw SSE native ProjectAction 请求携带 OpenAI-compatible `tools`；如仍发出 `project.action.*`，它们只能是加性事件，不得驱动前端副作用。
- `contextOptimization=false` 不触发 summary/file-selection；`contextOptimization=true` 且 files 有效时输出 context progress/annotation。
- `/api/chat/legacy` 如保留，必须是显式非主路径；旧前端可忽略 `chatRun` additive metadata。
- 正常完成保存 assistant message、usage，并把 run 标记为 `COMPLETED`。
- provider/credential 错误进入失败路径，错误结构兼容，partial message 策略正确。
- cancellation flag 可把 run 标记为 `CANCELLED`，释放 runtime state，并输出取消 metadata/error。
- `finishReason=length` 续写保持同一 run，不提前 completed，最终 assistant message 只保存一次，usage 累计。
- build/native 下 WebSocket Tool RPC final result 是续步、收口和前端执行副作用的唯一事实来源；不得再依赖 manifest、required files gate、旧 `tool-results` POST 或 `project.action.* -> ActionRunner` fallback。
- `/api/chat/runs/{runId}/observations` 不再存在；`/api/chat/runs/{runId}/tool-results` 只允许返回 disabled。
- 数据库事实链路无孤儿 run、孤儿 message。

## Forbidden Patterns

- 为了通过测试把 legacy data stream 留在默认 `/api/chat` 主路径。
- 要求前端必须传 `conversationId` 或必须消费 `chatRun` metadata。
- 每个 token 写库。
- 把 Redis lock/cancel 状态当作长期事实。
- 把完整 Cookie、明文 API key、完整 workspace 文件内容写入 chat persistence metadata。
- 在 Chat 模块重复实现 Context 模块内部 selection/annotation 逻辑。
- 把 2.2 未实现的完整会话列表、RAG、artifact/action 独立表纳入 Chat 主链路验收。

## Known Limits

- 本 spec 固定的是 Chat 主链路事实与兼容契约，不定义生产数据库初始化方式；真实运行仍需要 migration/schema 准备实际表结构。
- `chatRun` metadata 是 additive metadata，当前只保证前端可忽略，不承诺展示形态。
