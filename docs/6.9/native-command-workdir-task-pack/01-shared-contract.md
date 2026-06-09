# Shared Contract

## 强制契约表
| 字段名 | 必填/可选 | 生产方 | 消费方 | 用途 |
|---|---|---|---|---|
| `toolName` | 必填 | 工具调用方 | 工具路由层 | 路由到 `project_run_command` |
| `command` | 必填 | 工具调用方 | 后端命令归一化层、前端执行层 | 执行 shell 命令正文 |
| `cwd` | 可选 | 工具调用方、后端事件映射层 | 后端参数校验层、前端 action 聚合层、前端执行层、UI 状态 | 表达 `/home/project` 下 root-relative 执行目录 |
| `effectiveCwd` | 必填 | 后端目录规范化层、前端执行层 | 前端执行层、tool-results、测试断言 | 表达最终 WebContainer 绝对执行目录 |
| `originalCommand` | 必填 | 工具调用方 | 后端命令归一化层、tool-results、测试断言 | 保留归一化前命令 |
| `normalizedCommand` | 必填 | 后端命令归一化层 | 事件映射层、前端执行层、tool-results、测试断言 | 表达剥离非法或重复 `cd` 后的命令 |
| `commandForEvent` | 必填 | 后端命令归一化层 | 前端 action 聚合层、前端执行层 | 表达下发到 `project.action.command.requested` 的安全命令 |
| `cwdValidationStatus` | 必填 | 后端参数校验层、前端执行层 | 错误响应、action failed、测试断言 | 控制允许执行或拒绝执行 |
| `cwdValidationErrorCode` | 可选 | 后端参数校验层、后端命令归一化层、前端执行层 | 错误响应、action failed、tool-results、测试断言 | 输出稳定拒绝原因 |

## 字段约束
- `effectiveCwd` 固定等于 `/home/project` 或以 `/home/project/` 开头。
- `cwd` 省略时归一化为 `/home/project`。
- `cwd=""` 归一化为 `/home/project`。
- `cwd="."` 归一化为 `/home/project`。
- `cwd` 只允许 root-relative POSIX 路径。
- `cwd` 禁止以 `/` 开头。
- `cwd` 禁止以 `~` 开头。
- `cwd` 禁止 Windows drive prefix。
- `cwd` 禁止 NUL 或控制字符。
- `cwd` 任意 `..` segment 直接拒绝。
- `cwd` 规范化时将 `\` 替换为 `/`。
- `cwd` 规范化时忽略空 segment 和 `.` segment。
- `command` 起始位置只识别一段简单 `cd <dir> && <rest>`。
- `command` 起始位置只识别一段简单 `cd <dir> && <rest>` 或 `cd <dir>; <rest>`。
- `command` 引号内的 `cd /project` 保持原文。
- 无结构化 `cwd` 时，`command` 起始 `cd /project` 归一化到 `/home/project`。
- 无结构化 `cwd` 时，`command` 起始 `cd /project/<relative>` 归一化到 `/home/project/<relative>`。
- 无结构化 `cwd` 时，`command` 起始 `cd /home/project` 归一化到 `/home/project`。
- 无结构化 `cwd` 时，`command` 起始 `cd /home/project/<relative>` 归一化到 `/home/project/<relative>`。
- 无结构化 `cwd` 时，`command` 起始 `cd <relative>` 归一化到 `/home/project/<relative>`。
- 有结构化 `cwd` 时，等价 inline `cd` 必须剥离。
- 有结构化 `cwd` 时，冲突 inline `cd` 必须拒绝。
- 任意 `/tmp`、`~`、`../x`、`C:\x` 目标必须拒绝。

## 错误码
| 错误码 | 触发条件 |
|---|---|
| `COMMAND_EMPTY` | `command` trim 后为空 |
| `COMMAND_EMPTY_AFTER_NORMALIZATION` | 剥离起始 `cd` 后无可执行命令 |
| `COMMAND_CWD_OUT_OF_SCOPE` | inline `cd` 指向 `/home/project` 外 |
| `COMMAND_CWD_TRAVERSAL` | inline `cd` 包含越界 segment |
| `COMMAND_CWD_ABSOLUTE_FORBIDDEN` | inline `cd` 使用非 `/project`、非 `/home/project` 的绝对路径 |
| `COMMAND_CWD_INVALID` | inline `cd` 使用 `~`、Windows drive prefix、NUL 或控制字符 |
| `COMMAND_CWD_CONFLICT` | 结构化 `cwd` 与 inline `cd` 目标不一致 |
| `CWD_INVALID_TYPE` | `cwd` 不是字符串 |
| `CWD_ABSOLUTE_FORBIDDEN` | `cwd` 使用绝对路径 |
| `CWD_TRAVERSAL` | `cwd` 包含 `..` segment |
| `CWD_INVALID` | `cwd` 使用 `~`、Windows drive prefix、NUL 或控制字符 |
| `CWD_NOT_FOUND` | `cwd` 目标目录不存在 |
| `CWD_OUT_OF_SCOPE` | `effectiveCwd` 不等于 `/home/project` 且不以 `/home/project/` 开头 |

## 共享 Fixture
- `default-root`：`command="pwd"`，`cwd` 省略，`effectiveCwd="/home/project"`，`commandForEvent="pwd"`。
- `empty-cwd-root`：`command="pwd"`，`cwd=""`，`effectiveCwd="/home/project"`，`commandForEvent="pwd"`。
- `dot-cwd-root`：`command="pwd"`，`cwd="."`，`effectiveCwd="/home/project"`，`commandForEvent="pwd"`。
- `legacy-project-cd`：`command="cd /project && pwd"`，`normalizedCommand="pwd"`，`effectiveCwd="/home/project"`，`commandForEvent="pwd"`。
- `legacy-project-semicolon-cd`：`command="cd /project; pwd"`，`normalizedCommand="pwd"`，`effectiveCwd="/home/project"`，`commandForEvent="pwd"`。
- `legacy-project-subdir-cd`：`command="cd /project/apps/web && pwd"`，`normalizedCommand="pwd"`，`effectiveCwd="/home/project/apps/web"`，`commandForEvent="cd apps/web && pwd"`。
- `canonical-project-cd`：`command="cd /home/project && pwd"`，`normalizedCommand="pwd"`，`effectiveCwd="/home/project"`，`commandForEvent="pwd"`。
- `relative-inline-cd`：`command="cd apps/web && pwd"`，`normalizedCommand="pwd"`，`effectiveCwd="/home/project/apps/web"`，`commandForEvent="cd apps/web && pwd"`。
- `structured-cwd`：`command="pwd"`，`cwd="apps/web"`，`effectiveCwd="/home/project/apps/web"`，`commandForEvent="pwd"`。
- `structured-cwd-equivalent-inline`：`command="cd apps/web && pwd"`，`cwd="apps/web"`，`effectiveCwd="/home/project/apps/web"`，`commandForEvent="pwd"`。
- `structured-cwd-conflict`：`command="cd apps/api && pwd"`，`cwd="apps/web"`，`cwdValidationErrorCode="COMMAND_CWD_CONFLICT"`。
- `missing-cwd-rejected`：`command="pwd"`，`cwd="missing-dir"`，`cwdValidationErrorCode="CWD_NOT_FOUND"`。
- `absolute-cwd-rejected`：`command="pwd"`，`cwd="/home/project/apps/web"`，`cwdValidationErrorCode="CWD_ABSOLUTE_FORBIDDEN"`。
- `project-cwd-rejected`：`command="pwd"`，`cwd="/project"`，`cwdValidationErrorCode="CWD_ABSOLUTE_FORBIDDEN"`。
- `traversal-cwd-rejected`：`command="pwd"`，`cwd="../etc"`，`cwdValidationErrorCode="CWD_TRAVERSAL"`。
- `nested-traversal-cwd-rejected`：`command="pwd"`，`cwd="apps/../../etc"`，`cwdValidationErrorCode="CWD_TRAVERSAL"`。
- `tmp-inline-cd-rejected`：`command="cd /tmp && pwd"`，`cwdValidationErrorCode="COMMAND_CWD_ABSOLUTE_FORBIDDEN"`。
- `quoted-cd-unchanged`：`command="printf 'cd /project && pwd'"`，`normalizedCommand="printf 'cd /project && pwd'"`，`effectiveCwd="/home/project"`，`commandForEvent="printf 'cd /project && pwd'"`。
