# Spec 已删除功能迁移记录

## 背景

`docs/specs/` 默认记录当前项目事实，但部分文档混入了“旧功能/旧链路已删除或已退场”的历史描述，容易让后续接手者把阶段性删除决策误读成当前实现说明。

本记录承接 2026-06-19 从 spec 中迁出的历史删除项。后续如果需要追溯“为什么 spec 里不再提这些内容”，统一查这里，而不是把历史删除说明写回 spec。

## 已迁出的历史删除项

### Chat 主链路历史项

- `/api/chat/legacy` 已不再作为当前项目现状的一部分，相关历史隔离描述从 spec 移出。
- `/api/chat/runs/{runId}/observations` 已移除，不再作为当前 API 面的一部分。
- 旧的 `POST /api/chat/runs/{runId}/tool-results` 续步/收口链路已退场，不再作为当前 Tool RPC 闭环说明的一部分。
- `agent_chat_run.mode` 已从 ChatRun 事实字段中移除。
- Tool RPC 主闭环中旧的 `submissionId` 关联语义已退场，当前主关联键是 `commandId`。

### Prompt 与运行时历史项

- `bolt.prompt.chat-main.source` 独立分支控制已移除，Chat 主链路统一消费 Prompt resolution 结果。
- Chat 主 Prompt 历史上的 `<boltArtifact>/<boltAction>` 输出协议已不再作为当前模板契约说明的一部分。

### Streaming 装配历史项

- Chat typed SSE v2 主链路不再单独记录 provider raw SSE client / 自定义 normalizer 的历史退场过程。
- executor 侧旧的 `ProviderCredentialContext` 直传表述从 spec 移出，当前以 `ProviderRuntimeProfile` 作为统一消费对象。

## 当前写作边界

- `docs/specs/` 只记录当前仍存在的模块职责、链路、兼容面和高风险约束。
- 已经明确删除、停用、退场的功能或链路，优先写入 `docs/决策记录/`。
- 如果某条历史信息仍会影响当前兼容行为，只在 spec 中保留当前兼容事实，不保留删除过程描述。
- 像 `project.action.*` 事件、`ActionRunner` 等当前仓库里仍存在的兼容实现，不按“已删除历史”迁出。
