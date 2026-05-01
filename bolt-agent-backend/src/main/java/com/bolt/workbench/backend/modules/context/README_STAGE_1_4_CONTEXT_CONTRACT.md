# Stage 1.4 T01 Context Contract

## 1. 作用与引用规则

本文档用于固化阶段 1.4 `modules/context` 的旧项目兼容事实。

后续任务必须同时引用以下两份文档：

- `docs/第一阶段后端/1.4/任务拆解/02-兼容契约索引.md`
- `bolt-agent-backend/src/main/java/com/bolt/workbench/backend/modules/context/README_STAGE_1_4_CONTEXT_CONTRACT.md`

若两者出现冲突，以本文件记录的旧代码回查结果为准；若本文件未覆盖的约束，回退到 `02-兼容契约索引.md`。

本任务只冻结契约，不提前实现 1.5 `/api/chat`、SSE、RAG、长期记忆或数据库能力。

## 2. 回查来源

### 2.1 直接回查文件

- `bolt.diy/app/lib/.server/llm/constants.ts`
- `bolt.diy/app/lib/.server/llm/utils.ts`
- `bolt.diy/app/lib/.server/llm/create-summary.ts`
- `bolt.diy/app/lib/.server/llm/select-context.ts`
- `bolt.diy/app/types/context.ts`
- `bolt.diy/app/routes/api.chat.ts`

### 2.2 为确认常量补读的直接依赖

- `bolt.diy/app/utils/constants.ts`

## 3. 与契约索引相比必须显式记录的旧行为差异

1. `extractCurrentContext(...)` 只扫描最后一条 assistant message 的 `annotations`，并在遇到第一条 `codeContext` 或 `chatSummary` 后立即 `break`。旧实现一次扫描最多恢复一种 annotation，不会同时取回 summary 与 code context。
2. `selectContext(...)` 对“空选择”采取失败策略：当没有有效 include 文件时直接抛出 `Bolt failed to select files`，旧实现不存在“默认 no-selection result 且不中断”的降级。
3. “最多 5 个文件进入 context buffer”只体现在 prompt 约束里，旧代码没有硬性程序校验。
4. `createFilesContext(...)` 旧实现只过滤 ignored path 和 folder，不额外校验 `isBinary`、`content == null` 或文件大小；这些保护属于 1.4 新模块需要补齐的实现约束，不是旧 helper 已具备的行为。
5. `createSummary(...)` 在存在旧 `chatSummary.chatId` 但未找到对应 message id 时，会因为默认 `index = 0` 而退化为 `processedMessages.slice(1)`；这是旧代码的实际回退行为。

## 4. C00-C12 契约冻结

## C00. 旧文件与事实来源映射

| 旧文件 | 已确认事实 |
| --- | --- |
| `bolt.diy/app/lib/.server/llm/constants.ts` | `File`、`Folder`、`FileMap` 结构与 `IGNORE_PATTERNS` 来源。 |
| `bolt.diy/app/lib/.server/llm/utils.ts` | 用户消息 model/provider marker 清理、`simplifyBoltActions(...)`、`createFilesContext(...)`、`extractCurrentContext(...)` 来源。 |
| `bolt.diy/app/lib/.server/llm/create-summary.ts` | summary 生成链路、旧 summary 增量切片、summary prompt 结构来源。 |
| `bolt.diy/app/lib/.server/llm/select-context.ts` | available files 列表、current context buffer、include/exclude 协议、空结果失败行为来源。 |
| `bolt.diy/app/types/context.ts` | `ContextAnnotation`、`ProgressAnnotation`、`ToolCallAnnotation` 字段来源。 |
| `bolt.diy/app/routes/api.chat.ts` | progress 写入顺序、annotation 写回位置、usage 累加方式、contextOptimization/files gating 来源。 |

## C01. FileMap 输入契约

旧前端 `files` 是以绝对路径为 key 的 map，典型 key 形如：

```text
/home/project/src/App.tsx
```

value 结构来自 `constants.ts`：

```ts
type File = {
  type: 'file';
  content: string;
  isBinary: boolean;
  isLocked?: boolean;
  lockedByFolder?: string;
}

type Folder = {
  type: 'folder';
  isLocked?: boolean;
  lockedByFolder?: string;
}

type FileMap = Record<string, File | Folder | undefined>;
```

后端最小兼容输入模型仍应保留以下字段：

- `type`
- `content`
- `isBinary`
- `isLocked`
- `lockedByFolder`

旧 helper 的事实：

- `createFilesContext(...)` 只处理 `type == 'file'`。
- `selectContext(...)` 与 `getFilePaths(...)` 依赖 map key，而不是额外文件数组。
- 旧代码没有在 helper 内硬拦 `isBinary == true` 或 `content == null`，这些约束需要在 1.4 Java 实现中主动补齐。

## C02. 路径契约

工作目录常量来自 `bolt.diy/app/utils/constants.ts`：

```text
/home/project
```

旧实现中的路径规则：

- `files` 输入 key 默认是 absolute path。
- `getFilePaths(...)` 给 file selection prompt 的是过滤后的 absolute path 列表。
- `createFilesContext(...)` 默认输出 absolute `filePath`，只有 `useRelativePath == true` 或传入的 map key 本身就是相对路径时才输出 relative path。
- `selectContext(...)` 构造 current context buffer 时，会把旧 `codeContext.files` 的 relative path 匹配回 `files`，再用 relative key 重建 `contextFiles`，因此 current context buffer 中的 `<boltAction filePath="...">` 实际输出为 relative path。
- LLM 返回的 include path 既可能是 relative，也可能是 absolute。旧实现只做了部分归一化：
  - relative path 会补前缀 `/home/project/` 用于校验；
  - 返回 map 的 key 保留 LLM 原始 path；
  - `api.chat.ts` 在写回 `codeContext.files` annotation 时再移除 `/home/project` 前缀。

冻结规则：

- annotation 中的 `files` 必须最终写回 relative path。
- context buffer 最终协议需要 relative path。
- 后续 Java 实现必须显式维护 absolute/relative 双视图，不能依赖旧实现这种“到最后一刻再归一化”的隐式方式。

## C03. 忽略文件契约

`IGNORE_PATTERNS` 与契约索引一致，旧值如下：

```text
node_modules/**
.git/**
dist/**
build/**
.next/**
coverage/**
.cache/**
.vscode/**
.idea/**
**/*.log
**/.DS_Store
**/npm-debug.log*
**/yarn-debug.log*
**/yarn-error.log*
**/*lock.json
**/*lock.yml
```

旧实现用 `ignore` 库对 relative path 进行过滤，入口在：

- `createFilesContext(...)`
- `getFilePaths(...)`
- `selectContext(...)`

## C04. 旧 Context Annotation 契约

类型定义来自 `bolt.diy/app/types/context.ts`：

```ts
type ContextAnnotation =
  | { type: 'codeContext'; files: string[] }
  | { type: 'chatSummary'; summary: string; chatId: string };
```

`ProgressAnnotation` 与 `ToolCallAnnotation` 也在同文件中定义。

旧行为来自 `extractCurrentContext(...)`：

- 只读取最后一条 assistant message。
- 只扫描该 message 的 `annotations`。
- 遇到第一条 `codeContext` 或 `chatSummary` 就停止。
- 因此旧代码不会在一次扫描里同时恢复两种 context annotation。

这与“同时恢复旧 summary / code context”的理想目标不完全一致，后续任务必须在不破坏前端字段名的前提下显式处理该差异。

## C05. Progress Annotation 契约

结构定义来自 `bolt.diy/app/types/context.ts`：

```ts
type ProgressAnnotation = {
  type: 'progress';
  label: string;
  status: 'in-progress' | 'complete';
  order: number;
  message: string;
};
```

`api.chat.ts` 中 Context 阶段的旧写入顺序是：

1. `summary / in-progress / Analysing Request`
2. 生成 summary
3. `summary / complete / Analysis Complete`
4. 写回 `chatSummary` annotation
5. `context / in-progress / Determining Files to Read`
6. 选择文件
7. 写回 `codeContext` annotation
8. `context / complete / Code Files Selected`

补充事实：

- `order` 从 `1` 开始递增。
- Context 阶段只产出 progress data 和 annotation；真正 SSE 输出在旧 `api.chat.ts` 路由层。
- 阶段 1.4 新模块只能通过类似 `ContextProgressSink` 的抽象交出事件，不能直接依赖 SSE writer。

## C06. 消息清洗契约

用户消息清洗来自 `extractPropertiesFromMessage(...)`：

- 从文本中提取 `[Model: xxx]`。
- 从文本中提取 `[Provider: xxx]`。
- 提取后把两个 marker 从内容里移除。
- 若 `message.content` 是多模态数组，只取第一段 `type === 'text'` 文本参与 model/provider 提取与 summary/context 语义处理，其他非文本项保留在清洗结果里，但不会参与 `extractTextContent(...)` 的文本拼接。

assistant 消息清洗来自 `create-summary.ts` 与 `select-context.ts`：

- `simplifyBoltActions(...)` 仅对 `<boltAction ... type="file">...</boltAction>` 的内部内容做省略替换。
- 移除 `<div class=\"__boltThought__\">...</div>`。
- 移除 `<think>...</think>`。
- 旧实现的目标就是不要把完整生成代码再次送入 summary / file selection prompt。

## C07. Chat Summary 契约

旧 summary 生成链路来自 `create-summary.ts`：

- 先对 messages 做统一清洗。
- 调用 `extractCurrentContext(...)` 查找旧 `chatSummary`。
- 若存在旧 `chatSummary`：
  - 把其 `summary` 包进 `<old_summary>...</old_summary>`；
  - 使用其 `chatId` 在 `processedMessages` 里找切片起点；
  - 只总结该 id 之后的新消息。
- 若未找到 `chatId` 对应消息，旧代码会退化为从索引 `1` 之后开始切片。

summary prompt 固定标题结构如下：

- `# Project Overview`
- `# Conversation Context`
- `# Implementation Status`
- `# Requirements`
- `# Critical Memory`
- `# Next Actions`

`api.chat.ts` 中新 `chatSummary` annotation 的 `chatId` 取值为：

- `processedMessages.slice(-1)?.[0]?.id`

也就是本轮处理后最后一条 message 的 id。

## C08. File Context Selection 契约

旧 `select-context.ts` 要求 LLM 返回：

```xml
<updateContextBuffer>
    <includeFile path="path/to/file"/>
    <excludeFile path="path/to/file"/>
</updateContextBuffer>
```

旧实现确认的行为：

- 响应必须能匹配 `<updateContextBuffer>...</updateContextBuffer>`，否则抛错。
- `includeFile` / `excludeFile` 可出现多次。
- include path 若是 relative，会补 `/home/project/` 前缀参与校验。
- 不在 available files 列表中的路径会被忽略并记录日志，不会立即抛错。
- 已在 `currrentFiles` 中的路径不会重复 include。
- `excludeFile` 只会从临时 `contextFiles` 删除，但旧返回值不会带上“保留下来的旧文件”。
- 返回结果只包含“本轮新 include 的文件 map”，不是完整 context buffer 快照。
- 当最终 include 数量为 `0` 时直接抛错，不存在默认 no-selection 降级。
- “最多 5 个文件”只依赖 prompt 约束，没有代码级硬校验。

因此，后续 Java 实现不能想当然地把旧行为理解为“空结果安全降级”或“返回完整合并后的 buffer”。

## C09. Context Buffer 渲染契约

旧渲染函数来自 `createFilesContext(...)`，输出结构为：

```xml
<boltArtifact id="code-content" title="Code Content" >
<boltAction type="file" filePath="src/App.tsx">...</boltAction>
</boltArtifact>
```

旧实现事实：

- `<boltArtifact>` 的 `id` 固定为 `code-content`。
- `<boltArtifact>` 的 `title` 固定为 `Code Content`。
- 只对 `type == 'file'` 的条目渲染 `<boltAction type="file" ...>`。
- 不给代码加行号。
- `select-context.ts` 构造 current context buffer 时，`filePath` 实际是 relative path。

后续 1.4 实现还需要额外补齐：

- binary file 不进入 buffer。
- ignored path 不进入 buffer。
- annotation 对象不进入 buffer。

## C10. Usage 契约

旧 `api.chat.ts` 会分别累加：

- summary usage
- file selection usage
- 最终 response usage

Context 阶段本身只贡献 summary 和 file selection 的 usage；最终 usage annotation 在 response 完成时统一写出。

冻结要求：

- 1.4 `modules/context` 只返回 context 阶段 usage。
- 最终 usage event 的写回仍属于后续 Chat 模块职责。

## C11. 降级契约

旧 `api.chat.ts` 的 gating 行为：

- `filePaths.length == 0` 时，不执行 summary 和 file selection。
- `contextOptimization == false` 时，不执行 summary 和 file selection。

这两个分支在旧项目里是“跳过 context 阶段”，不是返回一个统一的 disabled DTO。

旧项目中的失败/降级事实：

- file selection 响应不合法：直接抛错。
- 没有有效 include 文件：直接抛错 `Bolt failed to select files`。
- 不存在 `strict-file-selection` 配置分支。
- 不存在 `max-context-files`、`recent-message-window`、`max-file-size-chars` 这些后端配置实现。

因此，`02-兼容契约索引.md` 中关于 disabled/no-selection/strict mode 的描述属于 1.4 新模块设计目标，不是旧代码现状；后续任务实现时必须在 README 与任务文档之间明确区分“旧行为”与“新模块落地策略”。

## C12. 模块依赖契约

旧实现没有独立的 `context` 后端模块，逻辑分散在 Remix route 与前端仓库 helper 中，因此“禁止依赖”主要来自阶段设计，而不是旧代码天然满足。

阶段 1.4 新模块冻结以下目标边界：

- 允许依赖 `modules/llm/application`、`modules/llm/domain`、`common/dto`、`contract/dto/stream`、Jackson 基础类型。
- 禁止直接依赖 `modules/llm/infrastructure/langchain4j/*`。
- 禁止直接依赖 `modules/model/infrastructure/langchain4j/*`。
- 禁止直接依赖 `infrastructure/web/SseResponseWriter`。
- 禁止直接依赖前端代码、WebContainer、MCP 工具执行。

旧 `api.chat.ts` 中与这些新边界相冲突的调用（如 route 层直接写 data stream、直接调 `MCPService`、直接拼装 response progress）不能照搬进 1.4 `modules/context`。

## 5. 对后续任务的直接约束

- `T02-T09` 不得重新解释 `chatSummary`、`codeContext`、progress、buffer 协议字段名。
- 若后续任务需要修复旧行为缺陷，必须先保证对旧前端输出的字段名与基本协议不回退。
- `T04` 必须显式处理“旧扫描只返回首个 annotation”的差异，不能默认旧行为可同时恢复两类 annotation。
- `T07` 必须显式决定 file selection 是返回“delta”还是“完整 buffer”，并通过契约测试防止偏差。
- `T08` 必须保留 `contextOptimization/files` gating，并把“跳过 context 阶段”建模为 1.4 的明确结果对象，而不是散落在 controller 条件分支里。
