# T05 Frontend Cwd Consumption

## 目标
- 让前端消费后端下发的 `cwd` 与 `effectiveCwd`。
- 让前端执行层按 `effectiveCwd` 执行命令。
- 让前端 action 状态、tool-result 状态与 `cwd` 契约一致。

## 前置依赖
- 完成 T02。
- 完成 T04。
- 读取 `00-control.md`。
- 读取 `01-shared-contract.md`。
- 读取 `04-task-structured-cwd-schema-and-backend-validation.md`。

## 允许修改范围
- `bolt-chat-stream` command event 类型。
- `project-action-event-v2` command 聚合类型。
- `project-action-effects` command action 组装。
- 前端 shell/start action 类型。
- `ActionRunner.#runShellAction(...)` 与 `ActionRunner.#runStartAction(...)` 的 `effectiveCwd` 消费。
- tool-result 摘要相关前端类型或测试。
- T05 单元测试、前端集成测试。

## 禁止修改范围
- `docs/6.9/native-command-workdir-governance-plan.md`。
- 后端 schema。
- 后端 `cwd` 规范化规则。
- 非 `project_run_command` 工具。
- 与命令执行无关的 UI 组件。

## 实现要求
- 前端 command 事件类型增加 `cwd?: string`。
- 前端 command 事件类型增加 `effectiveCwd?: string`。
- command effect 保留 `cwd`。
- command effect 保留 `effectiveCwd`。
- shell/start action 类型保留 `cwd`。
- shell/start action 类型保留 `effectiveCwd`。
- 前端执行层优先使用后端下发的 `effectiveCwd`。
- 无 `effectiveCwd` 时仅允许按 T02/P0 兼容路径回退到 `/home/project`。
- T04 生效后的结构化 `cwd` 事件禁止缺少 `effectiveCwd`。
- 结构化 `cwd` 存在时，前端不再重新解释绝对路径。
- 前端执行前包装为 `cd <effectiveCwd> && <commandForEvent>`。
- tool-result 摘要保留 `effectiveCwd` 或等价诊断信息。
- command 失败时仍形成 action failed 与 tool-result。

## 测试要求
- 覆盖 command 事件携带 `effectiveCwd="/home/project/apps/web"`。
- 覆盖前端 shell 执行包装 `cd /home/project/apps/web && npm install`。
- 覆盖前端 start 执行包装 `cd /home/project/apps/web && npm run dev`。
- 覆盖无 `effectiveCwd` 时回退到 `/home/project`。
- 覆盖结构化 `cwd` 事件缺少 `effectiveCwd` 时失败。
- 覆盖 command 失败时仍生成 tool-result。
- 覆盖 action 状态消费不回退到 `effectiveWorkdir`。

## 验收标准
- 前端命令执行消费 `effectiveCwd`。
- 前端命令执行只在 T02/P0 兼容路径下缺省回退 `/home/project`。
- shell/start 两条路径都覆盖 `effectiveCwd`。
- tool-result 摘要不丢失 `effectiveCwd` 诊断。
- T05 单测通过。
- T05 前端集成测试通过。

## 下游消费方
- T06 消费前端 `effectiveCwd` 执行证据。
- tool-result 诊断消费 `effectiveCwd` 摘要。
- Preview/终端闭环消费 T05 命令执行路径。
