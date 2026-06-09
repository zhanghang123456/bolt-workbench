# T04 Structured Cwd Schema And Backend Validation

## 目标
- 为 `project_run_command` 增加可选结构化字段 `cwd`。
- 在后端完成 `cwd` 规范化、越界校验、冲突校验。
- 在后端事件中稳定产出 `cwd` 与 `effectiveCwd`。

## 前置依赖
- 完成 T02。
- 完成 T03。
- 读取 `00-control.md`。
- 读取 `01-shared-contract.md`。
- 读取 `02-task-execution-root-command-normalization.md`。

## 允许修改范围
- `project_run_command` 参数 schema。
- `project_run_command` DTO 或参数解析结构。
- `project_run_command` 后端 `cwd` 规范化 helper。
- `project_run_command` 后端冲突校验 helper。
- `project_run_command` 事件 payload。
- `project_run_command` 契约 fixture。
- T04 单元测试与集成测试。

## 禁止修改范围
- `docs/6.9/native-command-workdir-governance-plan.md`。
- `workdir` 字段。
- 前端 action 类型。
- 前端执行层包装逻辑。
- 非 `project_run_command` 工具 schema。
- UI 组件。

## 实现要求
- 在 `project_run_command` 参数 schema 中新增 `cwd?: string`。
- `cwd` 省略时归一化为 `/home/project`。
- `cwd=""` 归一化为 `/home/project`。
- `cwd="."` 归一化为 `/home/project`。
- `cwd` 非字符串时返回 `CWD_INVALID_TYPE`。
- `cwd` 为绝对路径时返回 `CWD_ABSOLUTE_FORBIDDEN`。
- `cwd` 为 `~`、Windows drive、NUL、控制字符时返回 `CWD_INVALID`。
- `cwd` 规范化时将 `\\` 替换为 `/`。
- `cwd` 规范化时忽略空 segment 和 `.` segment。
- `cwd` 任意 `..` segment 直接返回 `CWD_TRAVERSAL`。
- 规范化结果只允许 `/home/project` 或 `/home/project/` 下路径。
- 目标目录不存在时返回 `CWD_NOT_FOUND`。
- `cwd` 存在时，等价 inline `cd` 必须剥离。
- `cwd` 存在时，冲突 inline `cd` 必须返回 `COMMAND_CWD_CONFLICT`。
- 后端事件 payload 增加 `cwd`。
- 后端事件 payload 增加 `effectiveCwd`。
- `commandForEvent` 继续只表达安全命令正文。

## 测试要求
- 覆盖 `cwd="apps/web"` 归一化为 `/home/project/apps/web`。
- 覆盖 `cwd=""` 归一化为 `/home/project`。
- 覆盖 `cwd="."` 归一化为 `/home/project`。
- 覆盖 `cwd="/home/project/apps/web"` 返回 `CWD_ABSOLUTE_FORBIDDEN`。
- 覆盖 `cwd="/project"` 返回 `CWD_ABSOLUTE_FORBIDDEN`。
- 覆盖 `cwd="../etc"` 返回 `CWD_TRAVERSAL`。
- 覆盖 `cwd="apps/../../etc"` 返回 `CWD_TRAVERSAL`。
- 覆盖 `cwd="missing-dir"` 返回稳定错误码。
- 覆盖 `cwd="missing-dir"` 返回 `CWD_NOT_FOUND`。
- 覆盖 `command="cd apps/web && pwd"` 与 `cwd="apps/web"` 可剥离 inline `cd`。
- 覆盖 `command="cd apps/api && pwd"` 与 `cwd="apps/web"` 返回 `COMMAND_CWD_CONFLICT`。
- 覆盖事件 payload 产出 `cwd` 与 `effectiveCwd`。

## 验收标准
- `project_run_command` schema 暴露单字段 `cwd`。
- 所有结构化目录输入在后端 spawn 前完成校验。
- 越界、冲突、绝对路径输入返回稳定错误码。
- 事件统一产出 `cwd` 与 `effectiveCwd`。
- T04 单测通过。
- T04 集成测试通过。

## 下游消费方
- T05 消费 `cwd` 与 `effectiveCwd` 事件字段。
- T06 消费 T04 fixture、错误码、事件契约。
- 工具调用方消费结构化 `cwd` schema。
