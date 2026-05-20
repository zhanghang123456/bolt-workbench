# 模型输出格式约束最佳实践与项目差距报告

日期：2026-05-20

## 结论

当前主流生产实践已经从“在 prompt 里要求模型按某种文本格式输出”，演进为“由模型供应商 API 或工具调用协议强制 JSON Schema / tool schema，再由应用层做语义校验、错误诊断和重试”。XML/标签仍有价值，但主要用于组织 prompt、分隔上下文和降低误解；它不是可靠的执行协议约束。

本项目目前仍依赖 `<boltArtifact>/<boltAction>` 文本协议来驱动文件与 shell action。这一协议适合继续作为 legacy 兼容层保留，但它不是强约束：模型仍可能输出孤立 `<boltAction>`、缺属性 action、未闭合 artifact 或夹杂无效 prose。短期应把协议要求收敛到后端 Prompt registry、记录 output contract metadata，并补充诊断/兼容兜底；中长期应把可执行 action 迁移到 provider-native tool/function schema 或统一的内部 tool schema。

## 调研来源

- OpenAI Structured Outputs：https://developers.openai.com/api/docs/guides/structured-outputs
- Anthropic Structured Outputs：https://platform.claude.com/docs/en/build-with-claude/structured-outputs
- Anthropic Tool Use：https://platform.claude.com/docs/en/agents-and-tools/tool-use/overview
- Anthropic XML prompt best practices：https://platform.claude.com/docs/en/build-with-claude/prompt-engineering/claude-prompting-best-practices#structure-prompts-with-xml-tags
- Gemini Structured Output：https://ai.google.dev/gemini-api/docs/structured-output
- LangChain Structured Output：https://docs.langchain.com/oss/python/langchain/structured-output

## 业界最佳实践

1. 优先使用 provider-native structured output。
   OpenAI、Anthropic、Gemini 都提供结构化输出能力；LangChain 也把 provider-native strategy 作为支持时的优先策略。它们的共同点是：把目标格式表达为 schema，让供应商侧约束输出，而不是只靠自然语言描述。

2. 把“执行动作”和“最终答案”分开建模。
   文件写入、shell 执行、外部 API 调用等应优先使用 tool/function schema；结构化最终答案适合 response schema。两者混在一段文本里时，后端只能事后解析，可靠性和可观测性都弱。

3. XML tags 用于 prompt 结构化，不用于强约束执行。
   Anthropic 仍建议用 XML tags 分隔 instructions、context、examples、input 等内容，这能降低 prompt 混淆。但 XML 输出只能让后处理更容易，不能替代 schema、tool use、应用校验和重试。

4. 应用层仍必须做语义校验。
   Gemini 文档明确指出结构化输出保证语法层 JSON，但不保证值语义正确。因此生产链路需要继续保留 validator、业务规则、错误分类、修复提示或重试策略。

5. Schema 要强类型、低复杂度、可版本化。
   推荐使用具体类型、enum、字段描述和较浅结构；过大的 schema 会带来供应商限制、延迟和维护成本。协议变更应以 version / output contract metadata 标记，便于灰度、回滚和观测。

6. 流式场景需要额外的边界设计。
   结构化输出与流式并非天然冲突，但不同供应商支持边界不同。执行型 action 如果在流中增量出现，应用需要定义 partial event、complete event、validation error event 和终态补偿。

## 本项目现状

当前项目的 Chat build 模式依赖 legacy 文本协议：

- 模型输出 `<boltArtifact>` 和内部 `<boltAction>`。
- 后端 `LegacyBoltArtifactParser` 解析文本。
- `ProjectActionNormalizer` 与 `ProjectActionValidator` 规范化为 typed `projectAction` events。
- 前端仍兼容 legacy token，同时逐步消费 typed events。

这个架构的优点是迁移成本低、对现有前端兼容性强、对多供应商通用。但差距也很明确：

- 输出协议靠 prompt 约束，不是供应商 schema 约束。
- `<boltAction>` 可孤立出现，后端此前只能解析失败或静默跳过。
- artifact/action 字段缺失、路径非法、未闭合结构只能事后修复。
- 以前前端 Prompt Library 能生成正常路径 system prompt，后端 DB registry 与前端 prompt 容易漂移。
- 本地 DB 可能出现 template 存在但 version/binding 缺失，导致 registry 看似有数据但 resolution 不可用。
- prompt snapshot/output contract 对 legacy artifact 协议的表达不够集中，排障时难以判断模型收到的是哪份协议约束。

## 差距评级

| 能力 | 主流生产做法 | 本项目改造前 | 差距 |
|---|---|---|---|
| 格式约束 | Provider-native schema / strict tool | Prompt 文本要求 XML 标签 | 高 |
| 执行动作 | Tool/function schema + app executor | `<boltAction>` 文本解析 | 高 |
| Prompt 来源 | 后端 registry / version / binding | 前后端 prompt 并存 | 高 |
| 观测 | Schema version / prompt snapshot / validation error | 部分 snapshot，协议 metadata 弱 | 中 |
| 兼容 | 旧协议可渐进迁移 | legacy 协议强绑定 UI | 中 |
| 容错 | validation + retry/repair + typed error | parser/validator 已有，孤立 action 诊断不足 | 中 |

## 本轮决策

短期不切换到 provider-native tool calling，因为这会影响现有 AI SDK stream、legacy artifact 渲染、typed `projectAction` event 并存和多 provider 兼容。本轮目标是先把 prompt 约束收敛到后端 DB registry，减少漂移并提高可观测性：

- Chat 主 prompt 正常路径走后端 DB registry。
- DB 缺失或异常只允许服务端内置 fallback，不依赖前端 system prompt。
- Seed 启动时修复 template、published version、enabled binding。
- Chat prompt output contract metadata 记录 legacy artifact 协议要求。
- 检测孤立完整 `<boltAction>` 时记录 warning，并用 synthetic artifact 包裹后继续解析作为兼容兜底。

## 后续目标方向

1. 定义内部 `ProjectActionToolSchema v2`，字段覆盖 file/shell/start/supabase action。
2. 在支持 structured output/tool use 的 provider 上灰度 provider-native schema。
3. 在不支持 strict schema 的 provider 上继续使用 legacy artifact prompt，但强制 validator + repair prompt。
4. 前端从 legacy artifact 文本展示逐步迁移到 typed events 为主，legacy token 仅保留展示兼容。
5. 将 prompt output contract、schema version、resolution source、renderedContentHash 写入统一 run metadata。
