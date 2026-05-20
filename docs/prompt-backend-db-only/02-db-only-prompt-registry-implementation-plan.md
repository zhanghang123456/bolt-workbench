# 后端 Prompt Registry DB-only 可执行改造方案

日期：2026-05-20

## 目标

把 Chat 主 prompt、低风险 prompt 和 Chat fragment 的正常路径统一收敛到后端 Prompt registry。前端只选择后端模板/profile 的 `promptId`，不再在正常 `/api/chat` 请求中生成或发送本地 system prompt。DB 缺失、binding 缺失或异常时，只允许服务端内置 fallback；前端 prompt 文件保留为 legacy/fallback-only。

## 冻结契约

- `/api/chat` 请求继续携带 `promptId`，但语义改为后端 chat prompt profile/template id。
- `promptId` 缺省、空值或 `default` 映射到 `chat.main.system`。
- `original` 映射到 `chat.main.system.original`。
- `optimized` 映射到 `chat.main.system.optimized`。
- 其他非空值按后端 template key 直传，用于后续灰度模板。
- 新增只读接口：`GET /api/prompts/chat-options`。
- 返回结构：`{ options: [{ id, label, description, templateKey, isDefault }] }`。
- Resolution source 固定为 `DATABASE`、`CACHE`、`SERVER_FALLBACK`、`EMERGENCY_DEFAULT`。

## 后端实施方案

### 1. Resolution

- `DefaultPromptResolutionService` 正常路径为 cache -> DB template/binding/version。
- 只有 `DATABASE` 结果写入 cache；`SERVER_FALLBACK` 不缓存成正常事实。
- DB miss、binding miss、DB exception 都进入服务端 fallback repository。
- 服务端 fallback 也缺失时才返回 `EMERGENCY_DEFAULT`。
- `LowRiskPromptAdapter` 遇到 `EMERGENCY_DEFAULT` 不把 emergency prompt 当业务模板输出，而是调用调用方提供的服务端 fallback。

### 2. Seed 修复

`DatabasePromptTemplateBootstrapSeeder` 启动时逐项修复内置模板：

- template 缺失则创建。
- published version 缺失则创建 seed 版本。
- enabled binding 缺失则创建默认 100% binding。
- 已有非空 published version 不覆盖，保护用户自定义版本。
- 已有 enabled binding 不覆盖，保护灰度/自定义路由。
- `chat.main.*` 版本写入 output contract metadata，记录 legacy `boltArtifact/boltAction` 协议。

必须 seed 的模板范围：

- Chat 主模板：`chat.main.system`、`chat.main.system.original`、`chat.main.system.optimized`。
- Enhancer：`enhancer.system`、`enhancer.user`、`llm.prompt-enhancer`。
- Context：`context.chat-summary`、`context.file-selection`、`context.buffer-update`。
- LLM direct：`llm.direct-call`。
- Chat fragments：ProjectAction v1、ProjectAction repair、runtime constraints、database instructions、scaffold policy。

### 3. Chat 主 prompt

- `ChatMainPromptAdapter` 通过 `PromptTemplates.resolveChatMainTemplateId(promptId)` 解析模板。
- 所有 Chat 主模板和 fragment 都走 `LowRiskPromptAdapter`。
- 变量至少包含 `system`、`contextBuffer`、`provider`、`model`。
- Snapshot context metadata 包含 `chatPromptSource=DB_ONLY`、`templateKey`、`promptId`。
- fragment 配置只决定是否追加，不再决定 prompt 来源模式。

### 4. ProjectAction 兼容诊断

- 继续兼容 legacy `<boltArtifact>/<boltAction>` 文本协议。
- 继续发射现有 typed `projectAction` events。
- 若完整 `<boltAction>` 孤立出现且 parser 未解析出 artifact，记录 warning。
- 兼容兜底：用 synthetic artifact 包裹后再交给 parser/normalizer，避免可恢复 action 丢失。

### 5. Prompt options API

- 新增 `PromptOptionsController`。
- 只暴露 chat prompt profile 元数据，不暴露 prompt 内容。
- 前端 Settings 使用该接口渲染选择器。

## 前端实施方案

- `app/routes/api.chat.ts` 保持 thin proxy，流式透传后端 `/api/chat`。
- 新增 `app/routes/api.prompts.chat-options.ts`，thin proxy 到后端 `GET /api/prompts/chat-options`。
- `PromptLibrary.getList()` 退化为 fallback metadata，不作为正常 system prompt 来源。
- `FeaturesTab` 启动时拉取 `/api/prompts/chat-options`，失败时只使用静态 fallback 选项。
- Chat request body 保留 `promptId`，不携带本地生成的 system prompt。
- 文案从使用 system prompt 改为选择后端 prompt template/profile。

## 验收测试

后端单测：

- Resolution：DB hit、cache hit、DB miss -> `SERVER_FALLBACK`、DB exception -> `SERVER_FALLBACK`、无 fallback -> `EMERGENCY_DEFAULT`。
- Seeder：空库创建 template/version/binding；已有 template 缺 binding 可修复；已有 custom published version 不覆盖；已有 enabled binding 不覆盖。
- Chat main：缺省 promptId -> `chat.main.system`；`original/optimized` 映射 profile；render 变量包含 `contextBuffer/provider/model`；ProjectAction fragment 走 registry。
- Chat regression：`ChatControllerTest` 继续通过。

前端检查：

- `pnpm typecheck` 通过。
- Settings 能读取后端 prompt options。
- 后端不可用时只退回静态选项列表。
- `/api/chat` 请求体只携带 `promptId`，不携带生成的 system prompt。

集成验收：

- 后端启动后，本地 DB 中 chat/enhancer/context/llm direct/fragment 模板均有 active template、published version、enabled binding。
- build-mode `/api/chat` run 的 prompt snapshot metadata 能看到模板 key、resolution source、artifact output contract。
- legacy `<boltArtifact>` 解析和 `projectAction` typed events 仍可工作。

## 回滚方案

- 不回滚数据库历史版本；通过 binding 指回旧 published version。
- 前端仍保留 fallback option metadata，后端 options API 暂不可用时设置页不阻断。
- 如果 DB registry 故障，resolution 自动进入 `SERVER_FALLBACK`。
- 如果 structured event 解析失败，legacy token stream 仍按原协议透传。

## 本轮执行清单

- 已单独提交既有 ChatRun cancel/cache 改动。
- 更新 Prompt 版本化长期契约，废止默认 IN_MEMORY / 禁止 DB-only 的旧规则。
- 后端完成 DB-first resolution source 与 `SERVER_FALLBACK` 命名。
- 后端完成 seed 修复逻辑与 chat output contract metadata。
- 后端新增 chat prompt options API。
- 前端完成 Settings prompt selector 与 Remix proxy。
- 保持 provider-native structured output/tool calling 为后续阶段，不在本轮切换。
