# T03 Prompt Root Guidance And P0 Regression

## 目标
- 更新 prompt 与工具描述的根目录辅助引导。
- 移除 `/project` 路径暗示。
- 完成优先级最高方案对应的 BUG-008 P0 真实回归。

## 前置依赖
- 完成 T02。
- 读取 `00-control.md`。
- 读取 `01-shared-contract.md`。
- 读取 `02-task-execution-root-command-normalization.md`。

## 允许修改范围
- `project_run_command` 工具描述文本。
- native-tools 主 prompt。
- prompt 快照测试。
- 工具描述快照测试。
- BUG-008 P0 回归脚本或验证记录。

## 禁止修改范围
- `docs/6.9/native-command-workdir-governance-plan.md`。
- 执行层校验逻辑与执行层包装逻辑。
- command 归一化逻辑。
- `cwd` schema。
- UI 组件。

## 实现要求
- 在工具描述中标明默认执行目录 `/home/project`。
- 在工具描述中禁止推荐 `cd /project && ...`。
- 在 prompt 中移除 `/project` 执行路径示例。
- 在 prompt 中保留 `/home/project` 作为默认根目录。
- 在 prompt 中优先使用根目录下的直接命令示例。
- 禁止在 prompt 中描述任何绕过执行层校验的方法。
- 禁止把 prompt 作为校验依据。
- 运行 BUG-008 同款提示词真实回归。
- 记录是否仍出现 `cd /project`。
- 记录是否仍出现 `/project` 权限错误。
- 记录是否进入真实 `project_run_command`。

## 测试要求
- 覆盖工具描述包含 `/home/project`。
- 覆盖工具描述不包含 `cd /project &&`。
- 覆盖 prompt 示例不包含 `/project`。
- 重跑 T02 单测。
- 运行 BUG-008 P0 真实前端或真实后端回归。

## 验收标准
- prompt 与工具描述只承担辅助引导。
- 执行层测试不依赖 prompt。
- 生成式调用示例不再使用 `cd /project && ...`。
- T03 快照测试通过。
- BUG-008 P0 回归不再出现 `/project` 权限错误。

## 下游消费方
- T04 消费 prompt 中的 `cwd` 结构化引导预留位。
- T06 消费 T03 快照结果与 BUG-008 P0 回归证据。
