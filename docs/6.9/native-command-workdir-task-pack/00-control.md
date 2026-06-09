# Native Command Cwd Task Pack Control

## 阶段目标
- T02：落地 `project_run_command` 默认根目录 `/home/project`、命令前缀归一化、前端执行层强制根目录包装。
- T03：落地 prompt 根目录辅助引导，并完成优先级最高方案对应的 BUG-008 P0 真实回归。
- T04：落地结构化 `cwd` schema、后端规范化、越界校验、冲突校验、事件字段扩展。
- T05：落地前端 `cwd` / `effectiveCwd` 类型消费、命令执行消费、tool-result 消费。
- T06：完成单测、集成、真实闭环、Playwright 收口验收。

## 边界
- 只覆盖 `project_run_command`。
- 唯一项目根目录固定为 `/home/project`。
- 结构化目录字段只使用 `cwd`。
- 绝对执行目录字段只使用 `effectiveCwd`。
- prompt 只承担辅助引导。
- 执行层承担最终命令执行边界。
- 不扩展到非 `project_run_command` 工具。

## 执行顺序
1. `01-shared-contract.md`
2. `02-task-execution-root-command-normalization.md`
3. `03-task-prompt-root-guidance-and-p0-regression.md`
4. `04-task-structured-cwd-schema-and-backend-validation.md`
5. `05-task-frontend-cwd-consumption.md`
6. `06-task-end-to-end-closure.md`

## 任务依赖
- T02 依赖 `01-shared-contract.md` 的 P0 命令契约。
- T03 依赖 T02 的命令归一化和前端执行层强制根目录包装。
- T04 依赖 T02 的默认根目录和命令归一化边界。
- T05 依赖 T02 的执行层包装和 T04 的 `cwd` / `effectiveCwd` 事件契约。
- T06 依赖 T02、T03、T04、T05 全部输出。

## 全局禁止事项
- 禁止修改 `docs/6.9/native-command-workdir-governance-plan.md`。
- 禁止在任务包内重新引入 `workdir` 字段。
- 禁止使用 `effectiveWorkdir`。
- 禁止将空字符串 `cwd` 判为错误。
- 禁止将 `/project` 作为真实执行 `cwd`。
- 禁止为 `/project` 增加目录、软链或运行时 fallback。
- 禁止接受 `/home/project` 外路径。
- 禁止用 prompt 替代后端校验或前端执行层包装。
- 禁止扩大到非 `project_run_command` 工具。

## 完成标准
- 无结构化 `cwd` 时命令固定从 `/home/project` 执行。
- `cd /project && ...` 不再原样进入前端 shell。
- `ActionRunner.#runShellAction(...)` 与 `ActionRunner.#runStartAction(...)` 执行前强制进入 `/home/project`。
- `ActionRunner.#validateShellCommand(...)` 不再为 `/project` 自动生成 `mkdir -p /project`。
- `cwd` 省略、`""`、`.` 均归一化为 `/home/project`。
- 后端事件与前端动作统一使用 `cwd`、`effectiveCwd`。
- BUG-008 真实回归不再出现 `/project` 权限错误。
- BUG-003 联合回归中 command success/error 均形成 tool-result。
