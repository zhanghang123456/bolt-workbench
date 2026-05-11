# Chat API Persistence Contract

## Purpose

固定 `/api/chat` legacy stream 兼容、ChatRun/Conversation/Message/Usage/primary ContextSnapshot 事实链路、异常终态与 continuation 的跨阶段稳定契约。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/modules/chat/**`
- `/api/chat` request / response / stream event 兼容行为
- ChatRun / Conversation / ChatMessage / ChatRunUsage 事实链路
- Chat persistence orchestration begin / complete / fail / cancel / timeout
- Chat 主链路接入 context snapshot、usage、run state、continuation 的任务

不适用于：

- `/api/llmcall` 与 `/api/enhancer`，见 `02-legacy-llm-api-compat.md`
- Context 模块内部 selection / annotation / snapshot 规则，见 `07-context-preparation-contract.md`
- 通用 MyBatis-Flex repository 边界，见 `08-persistence-repository-boundary.md`
- Redis key 与运行态降级通用规则，见 `09-runtime-cache-and-run-state.md`
- artifact/action 独立表、完整会话列表 API、RAG 或前端展示策略

## Authoritative Rules

### Legacy request compatibility

- `/api/chat` 必须兼容旧请求不传 `conversationId`；旧请求不应要求前端改结构。
- `conversationId` 只能是可选增强字段：
  - 未传：后端创建新 Conversation。
  - 已传：后端追加到已有 Conversation，并创建新的 ChatRun。
- 请求中的历史 `messages` 不应每次全量重复入库；默认只保存本次最后一条 user message。
- Cookie credential 兼容必须保留，但不得把明文 API key 或完整 Cookie 写入 PostgreSQL metadata。

### Legacy `/api/chat` stream compatibility

- `/api/chat` 响应仍是 SSE，不得改成普通 JSON。
- 兼容响应头至少保持：

```http
Content-Type: text/event-stream; charset=utf-8
Connection: keep-alive
Cache-Control: no-cache
Text-Encoding: chunked
```

- Progress event 必须保留 legacy 字段：`type`、`label`、`status`、`order`、`message`。
- response 阶段 progress 必须保留；summary/context 阶段只在 context optimization 实际启用时出现。
- 既有 annotation 类型不得被替换：`chatSummary`、`codeContext`、`usage`、`toolCall`。
- `chatRun` metadata annotation 是 2.2 后新增兼容 annotation，旧前端可忽略；不得要求前端必须消费它。

`chatRun` annotation 最小结构：

```json
{
  "type": "chatRun",
  "conversationId": "...",
  "runId": "...",
  "requestMessageId": "...",
  "assistantMessageId": "optional",
  "contextSnapshotId": "optional"
}
```

- `contextSnapshotId` 是 additive metadata，旧前端可忽略；不得要求旧前端必须消费它。
- 当 chat 主链路接入 runtime profile 后，允许继续以 additive 方式追加以下安全字段：
  - `provider`
  - `model`
  - `profileId`
  - `credentialSource`
  - `legacyUsed`
- `chatRun` annotation 中不得写入明文 credential，也不得写入 `secretHint`。

### ChatRun lifecycle

- 一个 `/api/chat` 请求默认对应一个 ChatRun；continuation segment 不单独创建新的 Conversation 或 ChatRun。
- 一个 ChatRun 最多关联一个 primary ContextSnapshot；ChatRun 应能通过 `contextSnapshotId` 快速定位该 primary snapshot。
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
- Context snapshot 可以独立事务；默认不应因为 snapshot 保存失败中断主模型调用。
- best-effort snapshot 保存失败不得阻断模型流式生成；strict 模式若被显式启用，可在流启动前把 snapshot 保存失败提升为本次 run 失败。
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
- Redis 不可用时，不得导致已创建 PostgreSQL run 永远无法进入终态。

### Continuation

- 当主模型返回 `finishReason=length` 时，不得过早输出 final usage / done 并标记 completed。
- 应按 continuation 策略继续生成，直到非 length 或达到最大 segment 限制。
- continuation 续写必须复用同一 ChatRun，并累计 usage。
- continuation 续写段不得重新调用 `ContextPreparationApplicationService`；复用第一次 context preparation 产物。

## Required Regression Checks

- 旧请求不传 `conversationId` 仍能流式响应，并创建 conversation/user message/run。
- 新请求传 `conversationId` 时追加 user message、新建 run，不新建 conversation。
- `/api/chat` SSE headers、response progress、legacy annotation、usage、`chatRun` metadata 保持兼容。
- `contextOptimization=false` 不触发 summary/file-selection；`contextOptimization=true` 且 files 有效时输出 context progress/annotation，并关联 run snapshot。
- `chatRun` metadata 中新增 `contextSnapshotId` 时旧前端仍可忽略，wire shape 不要求前端新增必填字段。
- 可通过 ChatRun 定位 primary ContextSnapshot；snapshot best-effort 失败不丢 done event。
- 正常完成保存 assistant message、usage，并把 run 标记为 `COMPLETED`。
- provider/credential 错误进入失败路径，错误结构兼容，partial message 策略正确。
- cancellation flag 可把 run 标记为 `CANCELLED`，释放 runtime state，并输出取消 metadata/error。
- `finishReason=length` 续写保持同一 run，不提前 completed，最终 assistant message 只保存一次，usage 累计。
- 数据库事实链路无孤儿 run、孤儿 message。

## Forbidden Patterns

- 为了通过测试修改 legacy `/api/chat` 协议。
- 要求旧前端必须传 `conversationId` 或必须消费 `chatRun` annotation。
- 要求旧前端必须消费 `contextSnapshotId`。
- 每个 token 写库。
- 把 Redis lock/cancel 状态当作长期事实。
- 把完整 Cookie、明文 API key、完整 workspace 文件内容写入 chat persistence metadata。
- 在 Chat 模块重复实现 Context 模块内部 selection/annotation 逻辑。
- 把 2.2 未实现的完整会话列表、RAG、artifact/action 独立表纳入 Chat 主链路验收。

## Known Limits

- 本 spec 固定的是 Chat 主链路事实与兼容契约，不定义生产数据库初始化方式；真实运行仍需要 migration/schema 准备实际表结构。
- `chatRun` annotation 是向后兼容的新增 metadata，当前只保证旧前端可忽略，不承诺前端展示形态。
- 本 spec 只固定“一次 ChatRun 一个 primary ContextSnapshot”；多 snapshot continuation 关系表不在当前稳定契约内。
