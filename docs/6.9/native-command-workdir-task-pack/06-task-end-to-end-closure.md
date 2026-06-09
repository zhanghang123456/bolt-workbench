# T06 End To End Closure

## 目标
- 验证 T02、T03、T04、T05 形成完整闭环。
- 验证优先级最高方案单独可用。
- 验证最终方案在结构化 `cwd` 场景可用。
- 验证 prompt 只作为辅助引导。

## 前置依赖
- 完成 T02。
- 完成 T03。
- 完成 T04。
- 完成 T05。
- 读取 `00-control.md`。
- 读取 `01-shared-contract.md`。
- 读取 `02-task-execution-root-command-normalization.md`。
- 读取 `03-task-prompt-root-guidance-and-p0-regression.md`。
- 读取 `04-task-structured-cwd-schema-and-backend-validation.md`。
- 读取 `05-task-frontend-cwd-consumption.md`。

## 允许修改范围
- `project_run_command` 端到端测试。
- `project_run_command` 契约 fixture。
- `project_run_command` smoke 测试脚本。
- 测试断言辅助工具。
- 闭环验收记录。

## 禁止修改范围
- `docs/6.9/native-command-workdir-governance-plan.md`。
- 已冻结字段名：`cwd`、`effectiveCwd`、`originalCommand`、`normalizedCommand`、`commandForEvent`。
- 非 `project_run_command` 工具。
- 与闭环验收无关的 UI 组件。
- 通过 prompt 绕过执行层校验。

## 实现要求
- 复用 `01-shared-contract.md` 的共享 fixture。
- 重启真实服务或真实工具执行宿主。
- 命中真实 `project_run_command` 调用入口。
- 记录真实端口或执行环境。
- 执行 `default-root` fixture。
- 执行 `empty-cwd-root` fixture。
- 执行 `dot-cwd-root` fixture。
- 执行 `legacy-project-cd` fixture。
- 执行 `legacy-project-semicolon-cd` fixture。
- 执行 `legacy-project-subdir-cd` fixture。
- 执行 `canonical-project-cd` fixture。
- 执行 `relative-inline-cd` fixture。
- 执行 `structured-cwd` fixture。
- 执行 `structured-cwd-equivalent-inline` fixture。
- 执行 `structured-cwd-conflict` fixture。
- 执行 `missing-cwd-rejected` fixture。
- 执行 `absolute-cwd-rejected` fixture。
- 执行 `project-cwd-rejected` fixture。
- 执行 `traversal-cwd-rejected` fixture。
- 执行 `nested-traversal-cwd-rejected` fixture。
- 执行 `tmp-inline-cd-rejected` fixture。
- 执行 `quoted-cd-unchanged` fixture。
- 对所有拒绝 fixture 断言未触发 spawn。
- 对所有成功 fixture 断言真实 `effectiveCwd`。
- 对所有成功 fixture 断言 `normalizedCommand`。
- 对所有成功 fixture 断言前端执行包装命令。
- 对 prompt 路径执行快照或生成调用检查。
- 命中前端触发链路时运行 Playwright MCP。
- 捕获 network、日志、tool-result 证据。
- 记录是否发生真实下游消费。

## 测试要求
- 运行 T02 单测。
- 运行 T03 快照与 BUG-008 P0 回归。
- 运行 T04 单测。
- 运行 T05 前端单测与集成测试。
- 运行 `project_run_command` 集成测试。
- 运行真实闭环 smoke 测试。
- 记录真实服务重启结果。
- 记录命中的真实端口或执行宿主。
- 记录 network、日志、tool-result、Preview 证据。

## 验收标准
- 无结构化 `cwd` 时返回 `/home/project` 执行证据。
- `cwd=""` 返回 `/home/project` 执行证据。
- `cwd="."` 返回 `/home/project` 执行证据。
- `cd /project && pwd` 返回 `/home/project` 执行证据。
- `cd /project; pwd` 返回 `/home/project` 执行证据。
- `cwd="apps/web"` 返回 `/home/project/apps/web` 执行证据。
- `cwd="missing-dir"` 在 spawn 前失败。
- 结构化 `cwd` 事件稳定携带 `effectiveCwd`。
- 绝对路径、越界路径、冲突路径在 spawn 前失败。
- 引号内 `cd /project` 保持原文。
- prompt 快照不包含 `/project` 执行示例。
- BUG-008 真实回归不再出现 `/project` 权限错误。
- BUG-003 联合回归中 command success/error 均形成 tool-result。
- 全部测试通过。

## 下游消费方
- 发布验收消费 T06 真实闭环证据。
- 回归测试体系消费 T06 fixture。
- 后续命令工具治理任务消费 T06 错误码、`effectiveCwd` 与真实回归样例。
