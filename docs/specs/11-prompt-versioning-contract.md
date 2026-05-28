# Prompt Versioning Contract

## Purpose

固定 Prompt 版本化长期契约：resolution、render、snapshot、cache、publication、低风险链路与 Chat 主 Prompt 项目内置默认路径 / 可选 DB override 接入。本文只沉淀后续阶段经常需要、且做错代价高的规则；不复述一次性任务拆解或管理 API DTO 字段细节。

## Scope

适用于：

- `src/main/java/com/bolt/workbench/backend/modules/llm/application/prompt/**`
- `src/main/java/com/bolt/workbench/backend/modules/llm/infrastructure/prompt/**`
- `src/main/java/com/bolt/workbench/backend/modules/llm/infrastructure/cache/**`
- `src/main/java/com/bolt/workbench/backend/modules/llm/api/PromptAdminController.java`
- Chat / Context / Enhancer 等链路接入 Prompt 版本化时的 adapter 设计

不适用于：

- `/api/chat` SSE envelope 本身，见 `10-chat-api-persistence-contract.md`
- `/api/llmcall` 与 `/api/enhancer` legacy transport 兼容，见 `02-legacy-llm-api-compat.md`
- 通用 MyBatis repository 边界，见 `08-persistence-repository-boundary.md`
- 通用 Redis run state / model cache 规则，见 `09-runtime-cache-and-run-state.md`

## Authoritative Rules

### Resolution

- Prompt resolution 输入维度固定为：`templateId`、`templateType`、`chatMode`、`provider`、`model`、`locale`、`environment`、`featureFlags`、`runId`、`conversationId`。
- 默认 resolution 使用项目内置 prompt，source 标记为 `PROJECT_FILE`。
- 只有当 `bolt.prompt.repository.primary=database-primary` 时才走 database binding/version；DB 缺失或异常时回退项目内置 prompt；项目内置 prompt 缺失时才使用 emergency default。
- Cache 命中返回时 source 必须标记为 `CACHE`；DB 命中写入 cache 时仍以 `DATABASE` 结果为事实来源。项目内置默认路径不需要写入 resolution cache。
- 线上默认只允许 `PUBLISHED` version。`DRAFT` 只有在 `allowDraft=true` 且 environment 非 `prod` 时可参与 resolution。
- Binding 匹配只考虑 `ENABLED` binding。空字段表示通配；`chatMode`、`locale`、`environment` 为大小写不敏感精确匹配；`providerPattern`、`modelPattern` 支持 `*` 通配。
- Feature flag binding 只有在 resolution command 的 `featureFlags` 包含该 flag 时才命中；空 feature flag 表示不受 flag 限制。
- Rollout 使用稳定 hash 分桶，seed 优先 `conversationId`，没有时使用 `runId`；无 seed 且 rollout 小于 100 时不得随机命中。
- 多个 binding 同时命中时，按 `priority`、specificity、`versionNo` 依次选高者；specificity 由非空的 `chatMode/providerPattern/modelPattern/locale/environment/featureFlag` 数量决定。

### Rendering

- 当前启用 renderer 只有 `SIMPLE_PLACEHOLDER` 与 `RAW`。
- `MUSTACHE` 只是保留枚举，不能在默认路径启用；如要启用必须先补 spec、实现和回归。
- `SIMPLE_PLACEHOLDER` 变量格式为双花括号包裹变量名，例如“左双花括号 + name + 右双花括号”；变量名只允许字母、数字、下划线、点和横线。
- 非 optional 变量缺失或值为 `null` 必须失败并使用 `PROMPT_RENDER_VARIABLE_MISSING`；optional 变量缺失渲染为空字符串。
- Render result 必须包含 `contentHash` 与 `renderedContentHash`，用于 snapshot、排查与 golden prompt 回归。

### Snapshot

- Snapshot 默认开启，但默认不保存 `renderedContent` 明文。
- Snapshot 默认保存 used variables，但必须先按敏感 key 脱敏，并对超长值截断。
- 敏感 key 匹配是包含式大小写不敏感匹配，例如 `apiKey`、`authorization`、`cookie`、`token` 等子串都必须被脱敏。
- Snapshot 写库必须通过 offload 边界；默认 best-effort，失败只记录日志，不中断主 LLM/Chat 流。
- 只有显式 `strict=true` 时，snapshot 保存失败才可以提升为调用失败。
- Snapshot 必须支持按 `runId` 查询，用于 admin/debug；查询结果不得绕过脱敏策略返回敏感变量明文。

### Cache and invalidation

- Prompt cache key 必须由 `PromptCacheKeyPolicy` 统一生成，调用点不得自行拼 Redis key。
- Resolution key 形态固定为 `bolt:prompt:resolution:{sha256}`；hash 输入必须覆盖 resolution 所有选择维度，feature flags 先排序后参与 hash。
- Template 级失效前缀固定为 `bolt:prompt:template:{templateKey}`。
- 发布 version、upsert binding、disable binding、rollback binding、修改 template status 后必须触发 template 级 cache invalidation。
- Cache / Redis invalidation 失败不得导致旧接口不可用；失效失败最多记录 warn。
- DB prompt bootstrap 默认关闭；只有显式启用 DB override/管理路径时才需要 seed 内置模板到数据库。

### Low-risk prompt adapter

- Enhancer、Context summary、file selection 等低风险链路接入 Prompt 版本化时，应统一走 `LowRiskPromptAdapter` 风格：resolution -> render -> snapshot；任何 RuntimeException 回退旧模板输出。
- Resolution 结果为 `EMERGENCY_DEFAULT` 时，adapter 不应把 emergency prompt 当作业务模板输出；应回退调用方提供的 legacy fallback。
- Adapter 必须把 provider、model、chatMode、environment、featureFlags、runId、conversationId 等上下文传给 resolution，不能只传 template key。

### Chat main prompt adapter

- Chat 主系统 Prompt 默认使用后端项目内置 prompt；显式启用 DB primary 后才走后端 Prompt registry override。DB 缺失或异常只能使用服务端内置 fallback，不得依赖前端拼 system prompt。
- `bolt.prompt.chat-main.source` 已废弃；Chat 主链路只消费统一 Prompt resolution 结果，不再维护独立的 chat-main source 分支。
- `/api/chat` 的 `promptId` 语义是后端 chat prompt profile/template id；缺省、空值或 `default` 必须映射到 `chat.main.system`。
- `original`、`optimized` 是后端 profile id，分别映射到 `chat.main.system.original` 与 `chat.main.system.optimized`。
- Chat 主 Prompt 进入版本化链路时，变量至少包含 legacy `system`、`contextBuffer`、`provider`、`model`，以保证 DB Prompt 可以包装旧 system prompt 而不是替代全部旧约束。
- Chat 主 Prompt snapshot 的 `runId` 必须优先使用真实 `ChatExecutionState.runId`；没有真实 DB runId 时才 fallback 到 requestId。
- `contextSnapshotId` 只能作为 additive metadata/变量参与，不得要求旧前端消费。
- Chat 主 Prompt render 任意异常必须回退服务端内置 fallback，不能破坏 `/api/chat` stream。
- Chat 主 Prompt 的 build profile 必须使用 `chat.main.system.native-tools`，output contract 记录 native ProjectAction tools；普通 discuss/profile 模板不得要求 legacy `<boltArtifact>/<boltAction>` 输出协议。

### Frontend prompt selector

- 前端 Prompt Library 在正常 `/api/chat` 路径中只能作为后端 profile selector 的 metadata fallback。
- 前端不得在正常 `/api/chat` 请求里生成或发送本地 system prompt。
- Settings 中的 prompt 选择器应读取后端只读接口 `GET /api/prompts/chat-options`；接口不可用时只能显示静态 fallback 选项，不得退回前端 prompt 拼装路径。

### Publication and admin API

- Prompt 管理 API 只能位于 internal/admin 路径；当前固定为 `/api/internal/admin/prompts`。
- Prompt 管理 API 默认关闭，必须通过 `FeatureFlagService.usePromptAdmin()` 显式放行；默认 route policy 不能暴露管理能力。
- Controller 只负责 feature gate 与 DTO 映射，不得直接依赖 repository、mapper 或 cache。
- 创建 version 默认生成 `DRAFT`，发布时才转为 `PUBLISHED` 并设置 `publishedAt`。
- Upsert binding 只能绑定 `PUBLISHED` version，并且 version 必须属于目标 template。
- Rollback 不得删除或改写历史 version；只能通过 upsert binding 指向旧 published version 实现。
- Disable binding 只能把 binding 状态改为 `DISABLED`，不得物理删除。
- 发布、binding upsert、disable/rollback 都必须经由 `PromptPublicationApplicationService` 并触发 cache invalidation。
- 管理 API 错误必须继续走 `BizException` / `ErrorCodes` / `ApiErrorDto` envelope。

## Required Patterns

### Prompt consumer path

```text
Consumer application service
  -> LowRiskPromptAdapter or dedicated adapter
  -> PromptResolutionService
  -> PromptRenderService
  -> PromptSnapshotApplicationService
  -> legacy fallback on failure
```

### Prompt publication path

```text
PromptAdminController
  -> FeatureFlagService.usePromptAdmin()
  -> PromptPublicationApplicationService
  -> Repository interfaces
  -> PromptCacheInvalidator
```

### Prompt resolution path

```text
PromptResolutionService
  -> project-file PromptTemplates / repository by default
  -> optional PromptCache + DB template / binding / version repositories when database-primary is configured
  -> Server fallback PromptTemplates / repository
  -> emergency default only as last resort
```

## Forbidden Patterns

- 让 Chat 主链路默认走前端本地 system prompt。
- 重新引入 `bolt.prompt.chat-main.source` 分支控制正常路径。
- 删除或弱化服务端 `PromptTemplates` 默认/fallback。
- 在 controller、Chat、Context、Enhancer service 中直接访问 MyBatis mapper 或 Redis key。
- 让 prompt 管理 API 复用 `/api/chat`、`/api/llmcall`、`/api/enhancer` 路径。
- 通过删除历史 version 实现回滚。
- 在 snapshot 中默认保存 rendered prompt 明文或敏感变量明文。
- 因 Redis/cache/snapshot 写入失败中断旧前端主调用。
- 启用 `MUSTACHE` 或其他新 renderer 而不补契约和回归测试。
- 在正常 `/api/chat` 请求中携带前端生成的 system prompt。

## Regression Checks

- Resolution 覆盖：project-file default、cache hit、DB hit、DB miss 到 `SERVER_FALLBACK`、DB exception 到 `SERVER_FALLBACK`、emergency default。
- Binding 覆盖：provider/model wildcard、feature flag、rollout seed、priority/specificity/versionNo 排序。
- Render 覆盖：RAW、SIMPLE_PLACEHOLDER、optional variable、missing required variable、MUSTACHE reserved failure。
- Snapshot 覆盖：runId 查询、敏感变量脱敏、长变量截断、storeRenderedContent=false、best-effort failure 不阻断。
- Low-risk adapter 覆盖：render 成功、emergency default fallback、RuntimeException fallback。
- Chat main 覆盖：缺省 promptId 解析 `chat.main.system`；`original/optimized` 解析后端 profile；真实 runId 优先；contextSnapshotId 传递；异常回退服务端 fallback；fragment 走 registry。
- Frontend 覆盖：Settings 拉取 `/api/prompts/chat-options`；后端失败仅用静态 metadata fallback；`/api/chat` 不发送前端生成 system prompt。
- Publication 覆盖：create draft、publish、upsert binding、rollback binding、disable binding、cache invalidation。
- Admin API 覆盖：feature flag disabled 返回 `PROMPT_ADMIN_DISABLED`；enabled 后只走 internal/admin 路径。

## Known Limits

- Prompt 管理 API 当前是 internal/admin 能力，不定义外部产品化权限模型。
- `MUSTACHE` 尚未启用。
- Prompt cache invalidation 当前以 template 级失效为稳定契约；更细粒度 key 索引可后续演进，但不得破坏 template 级失效语义。
