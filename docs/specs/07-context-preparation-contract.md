# Context Preparation Contract

## Purpose

固定 `modules/context` 对后续 Chat 阶段暴露的统一入口、输出语义、ContextSnapshot 事实边界和 legacy 兼容边界，避免以后重复猜测 context 是否启用、annotation 如何写回、progress 如何发出、snapshot 如何回放。

## Scope

适用于：

- `modules/context/**`
- 后续消费 `ContextPreparationApplicationService` 的 Chat / Stream 编排
- 修改 `chatSummary` / `codeContext` / context buffer / context progress 的任务
- 修改 ContextSnapshot / selected files / context replay query 的任务

不适用于：

- `/api/chat` HTTP transport
- SSE framing
- MCP / tool execution
- 最终 assistant 回复生成

## Authoritative Rules

- `modules/context` 对外统一入口是：

```java
ContextPreparationResult prepare(ContextPreparationCommand command, ContextProgressSink progressSink)
```

- `modules/context` 负责：
  - workspace 文件索引与过滤
  - 消息清洗
  - 旧 `chatSummary` / `codeContext` 恢复
  - chat summary 生成
  - file context selection
  - `<boltArtifact>` context buffer 渲染
  - context 阶段 usage 聚合

- `modules/context` 不负责：
  - HTTP Controller
  - SSE 写入
  - 最终 chat prompt 拼装
  - 最终 assistant 回复生成
  - 直接调用 LangChain4j executor

- `modules/context` 可以依赖 `modules/llm/application` 与 `modules/llm/domain`，但不能依赖 `modules/llm/infrastructure/langchain4j/*` 或 `infrastructure/web/SseResponseWriter`。
- 消费方（如 `modules/chat`）负责把 `ContextPreparationResult` 翻译为自身 stream event / prompt 输入；Context 模块本身不拥有最终 transport 与最终回复编排。
- `ContextSnapshot` 是 context 阶段的审计事实模型；`ContextPreparationResult` 只服务 Chat 执行链路，不得膨胀为持久化审计模型。
- `ContextSnapshotAssembler` 负责从 command、prepare 阶段产物、trace、usage、policy 与版本信息装配 snapshot；`ContextPreparationResult` 从 snapshot 派生轻量字段。
- snapshot 记录必须作为 context preparation 的 side effect 接入；不得反向改变 selection 算法、annotation 结构或 `ContextPreparationResult` 的业务语义。

## Disabled Semantics

- 当 `contextOptimization=false` 时，`ContextPreparationResult.enabled=false`，且不调用 summary / file-selection LLM。
- 当 `files` 经过索引与过滤后没有可用文件时，`ContextPreparationResult.enabled=false`，且不调用 summary / file-selection LLM。
- disabled result 仍保留：
  - `sanitizedMessages`
  - 恢复出的旧 annotation 快照
  - `metadata.disabledReason`

## Consumer Contract

- 消费方若启用 context，应优先使用 `sanitizedMessages` 继续后续 prompt 编排，而不是回退到原始未清洗消息。
- 消费方应把 `contextBuffer` 作为最终 LLM prompt 的上游输入之一；不要要求 Context 模块自己拼最终 chat system prompt。
- 消费方应把 `chatSummaryAnnotation` / `codeContextAnnotation` 映射到自己的 message annotation 事件通道，而不是把它们改写进 assistant 正文。
- `ContextUsage.totalUsage` 应作为 chat 全局 usage 累加的一个来源，由上游单一 usage accumulator 合并。
- continuation 续写段不得重新调用 `ContextPreparationApplicationService`，只能复用第一次 context preparation 的产物与结果。
- 若消费方需要持久化 context snapshot，应优先把 `runId` 传给 snapshot recorder；若当前分支拿不到 `runId`，必须显式降级并留下可追踪信号，而不是静默跳过。
- 消费方不得从 `ContextPreparationResult` 读取 trace、完整 metadata 或 PO；需要诊断时应通过 snapshot query 能力读取审计视图。

## Progress Contract

- Context 阶段只通过 `ContextProgressSink` 发出事件，不直接写 SSE。
- 固定 progress 事件顺序：
  1. `summary` / `in-progress` / `Analysing Request`
  2. `summary` / `complete` / `Analysis Complete`
  3. `context` / `in-progress` / `Determining Files to Read`
  4. `context` / `complete` / `Code Files Selected`

- `ContextProgressSink` 事件中保留 legacy 字段：
  - `type = "progress"`
  - `label`
  - `status`
  - `message`

- `order` 不在 Context 模块内做全局分配，由上游编排层决定。

## Annotation And Buffer Contract

- `chatSummary` annotation 字段名必须保持：

```json
{
  "type": "chatSummary",
  "summary": "...",
  "chatId": "..."
}
```

- `chatSummary.chatId` 使用“本轮最后一条处理后消息 id”。

- `codeContext` annotation 字段名必须保持：

```json
{
  "type": "codeContext",
  "files": ["src/App.tsx"]
}
```

- `codeContext.files` 只能写 relative path。
- 不存在于 `WorkspaceFileIndex` 中的路径不能写入 `codeContext` annotation。

- context buffer 必须保持 legacy 结构：

```xml
<boltArtifact id="code-content" title="Code Content" >
<boltAction type="file" filePath="src/App.tsx">...</boltAction>
</boltArtifact>
```

- `filePath` 只能是 relative path，不能输出 `/home/project/...`。

## Selection And Degrade Rules

- file selection 响应仍使用 legacy XML-like 协议：

```xml
<updateContextBuffer>
    <includeFile path="path/to/file"/>
    <excludeFile path="path/to/file"/>
</updateContextBuffer>
```

- include / exclude path 必须先归一化再匹配 `WorkspaceFileIndex`。
- 已在当前 buffer 中的文件不能重复 include。
- 默认最多选择 `bolt.context.max-context-files` 个文件；可由单次 command 覆盖。
- LLM 返回不存在的路径时：
  - 忽略该路径
  - 不写入 annotation
  - 不写入 context buffer

- 当 selection 后无有效文件时：
- `strict-file-selection=false`：降级返回空 selection，不中断总编排
  - `strict-file-selection=true`：抛业务异常

## Snapshot Persistence Contract

- 默认 snapshot 事实必须能解释：
  - `summary`
  - selected / included / truncated files
  - context buffer 是否保存及 hash
  - trace / warning / error / latency
  - usage 汇总
  - input fingerprint
  - prompt / model / provider / policy version
- 默认 snapshot 只保存 buffer 摘要与安全元数据；生产默认不保存完整 `context_buffer_text`。
- selected file 默认只保存 path/type/reason/char count/token estimate/content hash 等诊断元数据，不保存文件正文。
- 默认不保存完整 workspace 文件内容。
- snapshot 持久化失败时：
  - 记录日志与 trace
  - 不改变原有 context preparation 返回值
  - 不把错误传播为 chat 主链路失败，除非调用方明确把它提升为前置条件

## Snapshot Query Contract

- `ContextSnapshotQueryService` 是 context replay 诊断的应用层入口。
- 至少支持按 `runId`、`snapshotId` 查询 snapshot，并能查询 snapshot selected files。
- query view 可以解释 summary、selected / included / truncated files、buffer 是否可回放、trace、usage、fingerprint、prompt/model/provider/policy version。
- query view 不返回 PO，不返回 selected file 正文；当 buffer 未保存时，必须显式表达不可回放，不得伪造正文。
- trace / metadata 输出前必须过滤 credential、cookie、authorization、api key 等敏感键。

## Usage Contract

- `ContextUsage` 只聚合 context 阶段 usage：
  - summary usage
  - file selection usage
  - total usage

- 最终 assistant 回复 usage 不属于 Context 模块职责。

## Regression Checks

- `contextOptimization=false` 时不调用 summary / file selection
- 无可用文件时 `enabled=false`
- `chatSummary.chatId` 锚定最后一条处理后消息
- `codeContext.files` 只含 relative path
- context buffer 中 `filePath` 不含 `/home/project/`
- 非严格模式下空 selection 不抛错
- 严格模式下空 selection 抛业务异常
- snapshot 默认不保存完整文件内容
- snapshot 持久化失败时，`ContextPreparationResult` 与 annotation/buffer 语义不变
- `ContextPreparationResult` 不包含完整 trace、大型 metadata 或 PO
- snapshot query 在 buffer 未保存时返回不可回放语义
- selected files query 不返回文件正文

## Forbidden Patterns

- 在 Chat 模块里重复实现 context 启停判断
- 在 Context 模块里直接拼最终 chat system prompt
- 在 Context 模块里直接写 SSE / stream event
- 让不存在文件进入 annotation 或 context buffer
- 绕过 `ContextPreparationApplicationService` 分散调用 summary / selection 子服务
- 在 continuation 续写时重新跑 summary / file selection
- 让 `ContextPreparationResult` 承载持久化审计大对象
- 从 query service 向 application/controller 泄漏 PO 或文件正文
