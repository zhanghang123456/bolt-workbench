# T02 Execution Root And Command Normalization

## 目标
- 固定 `project_run_command` 默认执行根目录为 `/home/project`。
- 归一化 command 起始 `cd` 前缀。
- 在前端执行层强制 `cd /home/project && ...` 包装。
- 阻断 `/project` 作为真实执行目录进入 shell。

## 前置依赖
- 读取 `00-control.md`。
- 读取 `01-shared-contract.md`。

## 允许修改范围
- `project_run_command` 后端命令归一化入口。
- `project_run_command` 后端事件映射入口。
- `ActionRunner.#runShellAction(...)`。
- `ActionRunner.#runStartAction(...)`。
- `ActionRunner.#validateShellCommand(...)`。
- T02 单测、集成测试、fixture。

## 禁止修改范围
- `docs/6.9/native-command-workdir-governance-plan.md`。
- `cwd` schema。
- 非 `project_run_command` 工具。
- UI 组件。
- 非命令执行链路业务逻辑。

## 实现要求
- 新增默认项目根目录常量 `/home/project`。
- 新增 `project_run_command` 专用命令归一化 helper。
- 在后端归一化 `command` trim 后空值。
- 仅识别 command 起始位置的一段简单 `cd <dir> && <rest>` 或 `cd <dir>; <rest>`。
- 识别 `cd /project`。
- 识别 `cd /project/<relative>`。
- 识别 `cd /home/project`。
- 识别 `cd /home/project/<relative>`。
- 识别 `cd .`。
- 识别 `cd <relative>`。
- 将 `/project` 映射到 `/home/project`。
- 将 `/project/<relative>` 映射到 `/home/project/<relative>`。
- 去除已归一化根目录或子目录前缀后的起始 `cd`。
- 生成 `originalCommand`、`normalizedCommand`、`commandForEvent`、`effectiveCwd`。
- 起始 `cd` 归一化后无命令正文时返回 `COMMAND_EMPTY_AFTER_NORMALIZATION`。
- `/tmp`、`~`、Windows drive、NUL、控制字符、越界 `..` 起始 `cd` 直接拒绝。
- 后端命令事件使用 `commandForEvent`，不再透传原始 `/project` 命令。
- `ActionRunner.#runShellAction(...)` 执行前统一包装为 `cd /home/project && <commandForEvent>`。
- `ActionRunner.#runStartAction(...)` 执行前统一包装为 `cd /home/project && <commandForEvent>`。
- `ActionRunner.#validateShellCommand(...)` 不再为 `/project` 自动生成 `mkdir -p /project`。
- `ActionRunner.#validateShellCommand(...)` 不再把错误绝对路径修复成可执行路径。

## 测试要求
- 覆盖 `command="pwd"` 执行 `effectiveCwd="/home/project"`。
- 覆盖 `command="cd /project && pwd"` 归一化为 `normalizedCommand="pwd"`。
- 覆盖 `command="cd /project/app && npm install"` 归一化为 `effectiveCwd="/home/project/app"`。
- 覆盖 `command="cd /home/project && pwd"` 归一化为 `normalizedCommand="pwd"`。
- 覆盖 `command="cd app && npm test"` 归一化为 `effectiveCwd="/home/project/app"`。
- 覆盖 `command="cd /tmp && npm install"` 拒绝。
- 覆盖 `command="cd ../x && npm install"` 拒绝。
- 覆盖 `command="cd C:\\x && npm install"` 拒绝。
- 覆盖引号内 `cd /project` 保持原文。
- 覆盖前端 shell/start 执行前包装 `cd /home/project && ...`。
- 覆盖 `/project` 不再触发 `mkdir -p /project`。

## 验收标准
- `project_run_command` 无结构化 `cwd` 时固定在 `/home/project` 执行。
- `cd /project && ...` 不再原样进入前端 shell。
- shell/start 两条执行路径都完成根目录包装。
- `/project` 不再被自动创建。
- T02 单测通过。
- T02 集成测试通过。

## 下游消费方
- T03 消费 `/home/project` 默认根目录边界。
- T03 消费 `originalCommand`、`normalizedCommand`、`commandForEvent`、`effectiveCwd`。
- T04 消费 T02 命令归一化 helper。
- T05 消费前端强制根目录包装基线。
- T06 消费 T02 fixture 和真实回归口径。
