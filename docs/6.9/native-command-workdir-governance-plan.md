# Native `project_run_command` 工作目录治理改造方案

## 1. 目标

本方案用于修复 native ProjectAction 中 `project_run_command` 对工作目录约束不足的问题，避免模型输出的 `cd /project && ...` 之类错误路径直接进入 WebContainer 执行层，并为后续结构化 `workdir/cwd` 能力建立稳定边界。

核心目标：

1. 执行层默认且强制以 `/home/project` 作为项目根目录。
2. `project_run_command` 在落地为 `shell.action` / `start.action` 前完成命令归一化，拦截或改写错误工作目录。
3. 后续在 native tool schema 中增加可选结构化工作目录字段，只允许 `/home/project` 下的相对路径。
4. Prompt 只作为模型引导，不作为安全边界；所有边界必须在后端归一化/校验与前端执行层兑现。
5. 修复后要能支撑 BUG-008 的真实回归，同时不放大 BUG-003 中 observation/tool-results 闭环的间歇性风险。

## 2. 当前证据与现状问题

### 2.1 BUG-008 证据

当前真实前端测试中，模型多次生成：

```bash
cd /project && npm install
```

该命令在当前 WebContainer 环境里失败：

```text
mkdir: EACCES: permission denied, mkdir '/project'
```

前端已有稳定工作目录约定：

- `bolt.diy/app/utils/constants.ts` 中 `WORK_DIR=/home/project`
- WebContainer 运行态的真实项目根目录是 `/home/project`
- 旧前端 prompt 体系也长期以 `/home/project` 作为 cwd

问题不在 WebContainer 随机切换目录，而是 native-tools 主链路没有把“命令必须以 `/home/project` 为根”做成硬边界。当前后端 native prompt 强调“文件写完后必须调用 `project_run_command` 启动项目”，但没有同等级别地约束工作目录；更重要的是，即使补 prompt，模型仍可能输出错误 cwd。

### 2.2 BUG-003 相关证据

BUG-003 显示当前 ReAct observation 闭环存在条件触发问题：

- 有些真实 UI run 能发出 `/api/chat/runs/{runId}/tool-results` 并完成。
- 有些 run 没有发出 `/tool-results`，最终 `Tool result timeout`。
- 后端隔离验证中，精确构造当前 step 的 tool-results POST 可返回 200 并触发 `agent.step.observed`。

这说明 `project_run_command` 工作目录治理不能依赖“后续模型自我修复”或“prompt 再提醒一次”。一旦错误命令进入执行层，它可能直接导致命令失败、Preview 不可用，并与 observation 回传间歇性问题叠加，形成难以定位的失败链路。

### 2.3 当前代码链路问题

当前相关链路是：

1. 后端 `ProjectActionToolDescriptors` 暴露 `project_run_command`，参数核心只有 `command`。
2. `NativeToolCallAdapter.convertRunCommand(...)` 读取 `command`，通过 `ProjectActionValidator.validateCommand(...)` 后直接映射为 `shell.action`。
3. `ProjectActionStreamEventMapper.shellAction(...)` 只在 payload 放入 `command` 和 `requiresApproval`，没有工作目录语义。
4. 前端 `ProjectActionV2Aggregator` / `applyProjectActionEffect` 把 `project.action.command.requested` 转成 `{ type: 'shell', content: command }`。
5. `ActionRunner.#runShellAction(...)` 和 `#runStartAction(...)` 把 `action.content` 原样交给 `shell.executeCommand(...)`。
6. `ActionRunner.#validateShellCommand(...)` 对 `cd` 到不存在目录的命令会尝试补 `mkdir -p <target> && cd <target>`，这会把错误的 `/project` 进一步放大为权限错误。

结论：当前缺少“项目命令工作目录治理层”。危险点不只是 prompt 缺句子，而是 backend adapter、stream payload、frontend action、shell 执行前都没有稳定表达或执行 cwd。

## 3. 优先级最高方案：默认根目录强制与命令归一化

这是应优先落地的热修方案，不要求先改 native tool schema，也不要求模型立刻学会新字段。

### 3.1 方案原则

1. 将 `/home/project` 定义为唯一项目执行根目录。
2. 对所有 native `project_run_command` 统一应用命令治理，不允许错误 cwd 原样下发。
3. 对模型误用的 `/project` 做确定性归一化，而不是让前端尝试创建 `/project`。
4. 对非项目根下的绝对路径直接拒绝，不提供 fallback。
5. 前端执行层每次执行 shell/start 命令前都强制回到 `/home/project`，避免继承上一次终端 cwd。

### 3.2 后端归一化规则

建议新增一个集中策略类，例如 `ProjectCommandWorkdirPolicy`，由 `NativeToolCallAdapter` 调用；不要把规则散落在 prompt、mapper 或前端。

输入为 raw `command`，输出为：

```text
effectiveRoot = "/home/project"
effectiveRelativeWorkdir = ""
normalizedCommand = "<去掉错误/重复 cd 前缀后的命令>"
commandForEvent = "<保持现有 command payload 可表达的安全命令>"
```

P0 不要求改 native tool schema，也不要求改 `project.action.command.requested` 的 payload 结构。因此当归一化结果需要在子目录执行时，后端可以把 `commandForEvent` 表达为安全相对 `cd`：

```bash
cd packages/web && npm install
```

前端执行层再统一包装为：

```bash
cd /home/project && cd packages/web && npm install
```

这既保留子目录语义，又保证错误的 `/project`、`/tmp` 等绝对路径不会原样触达 shell。

归一化规则：

1. `command` 先做 trim；空命令仍按现有 `COMMAND_EMPTY` 拒绝。
2. 识别命令开头的简单 `cd <dir> && <rest>` 形式，仅处理开头一段，不解析引号内复杂 shell。
3. `cd /project && npm install` 归一化为根目录下执行 `npm install`，`commandForEvent=npm install`。
4. `cd /project/app && npm install` 归一化为 `/home/project/app` 下执行 `npm install`，P0 `commandForEvent=cd app && npm install`。
5. `cd /home/project && npm install` 归一化为根目录下执行 `npm install`。
6. `cd /home/project/app && npm install` 归一化为 `/home/project/app` 下执行 `npm install`。
7. `cd . && npm install` 归一化为根目录下执行 `npm install`。
8. `cd app && npm install` 可以保留为相对目录语义，但必须规范化为 `/home/project/app` 下执行，P0 `commandForEvent` 只允许安全相对 `cd app && npm install`。
9. `cd /tmp && npm install`、`cd ~ && ...`、`cd ../x && ...`、`cd C:\x && ...` 一律拒绝。
10. 结构化 `cwd` 解析后的目标目录必须存在；不存在时返回稳定错误码，不进入执行层。
10. 没有 `cd` 前缀的命令默认在 `/home/project` 执行。

拒绝时输出 `action.error`，不要继续下发 `shell.action`。建议新增错误码：

- `COMMAND_WORKDIR_OUT_OF_SCOPE`
- `COMMAND_WORKDIR_TRAVERSAL`
- `COMMAND_WORKDIR_ABSOLUTE_FORBIDDEN`
- `COMMAND_WORKDIR_INVALID`

### 3.3 前端执行层强制根目录

后端归一化后，前端仍必须做执行层兑现。当前 `BoltShell.executeCommand(...)` 只有 command 字符串参数，因此 P0 优先采用稳定包装：

```bash
cd /home/project && <commandForEvent>
```

落点：

- `ActionRunner.#runShellAction(...)`
- `ActionRunner.#runStartAction(...)`

要求：

1. shell/start 两类命令都必须通过同一个执行前归一化入口。
2. 执行前不要信任当前交互式终端所在目录。
3. `#validateShellCommand(...)` 不能再对绝对 `cd /project` 这类路径自动补 `mkdir -p`。
4. 若保留 `#validateShellCommand(...)` 的辅助能力，只能对 `/home/project` 下的相对路径生效。
5. 记录到 tool-results 的 command 应使用最终执行命令或同时携带 raw/normalized 摘要，便于排查 BUG-003/BUG-008。

### 3.4 Prompt 辅助修改

后端 native-tools 主 prompt 可以同步补充：

```text
The project root is /home/project. All project_run_command commands run from /home/project by default.
Do not use /project. Do not cd to absolute paths outside /home/project.
Prefer commands such as npm install and npm run dev without a leading cd.
```

但这只是降低模型误输概率，不是验收边界。验收必须以归一化/拒绝和执行层行为为准。

## 4. 最终方案：增加结构化 `workdir/cwd` 能力

最终方案建立在第 3 节之上，增加 `project_run_command` 的可选结构化工作目录字段，让模型不需要把 cwd 塞进 shell 字符串。

### 4.1 Schema 形态

建议 wire 字段统一使用 `cwd`，文档语义称为 workdir/cwd；不要同时暴露 `workdir` 和 `cwd` 两个等价字段，避免模型混用。

示例：

```json
{
  "type": "object",
  "description": "Suggest a project workspace command for the user to run.",
  "additionalProperties": false,
  "properties": {
    "command": {
      "type": "string",
      "description": "Project workspace command. Do not include a leading cd for workspace navigation."
    },
    "cwd": {
      "type": "string",
      "description": "Optional workspace-root-relative directory under /home/project. Omit or use . for the project root. Absolute paths are not allowed."
    }
  },
  "required": ["command"]
}
```

合法值：

- 省略 `cwd`
- `""`
- `.`
- `src`
- `packages/web`

非法值：

- `/project`
- `/home/project`
- `/tmp`
- `..`
- `../app`
- `app/../../x`
- `C:\project`
- `~/project`
- 含控制字符或 NUL 的值

### 4.2 规范化与越界校验

结构化 cwd 必须按 WebContainer POSIX 语义规范化，不应直接依赖宿主 OS 的 `Path.toRealPath()` 结果，因为后端可能运行在 Windows。

规范化步骤：

1. 将反斜杠替换为 `/`。
2. trim 后空值或 `.` 视为项目根。
3. 拒绝以 `/`、`~`、Windows drive prefix 开头的值。
4. 按 `/` 切 segment，忽略空 segment 和 `.`。
5. 任何 `..` segment 直接拒绝。
6. 组合出 `effectiveCwd=/home/project/<normalizedRelativeCwd>`。
7. 最终字符串必须等于 `/home/project` 或以 `/home/project/` 开头。

命令字段仍要经过现有高风险命令校验。推荐顺序：

```text
parse arguments
normalize cwd
normalize leading cd in command
detect cwd/inline cd conflict
validate normalized command risk
emit command event with command + cwd
```

冲突规则：

1. 如果 `cwd` 已提供，`command` 又以 `cd <dir> &&` 开头：
   - `<dir>` 与 `cwd` 等价时，可以剥离 inline `cd`。
   - `<dir>` 与 `cwd` 不等价时，拒绝 `COMMAND_WORKDIR_CONFLICT`。
2. 如果 `cwd` 未提供，仍沿用第 3 节的 inline `cd` 归一化能力。
3. 任何归一化后越界的目录都拒绝，不回退到根目录。

### 4.3 事件与前端执行

后端 `project.action.command.requested` payload 增加：

```json
{
  "command": "npm install",
  "cwd": "packages/web",
  "effectiveCwd": "/home/project/packages/web",
  "requiresApproval": true
}
```

其中：

- `cwd` 是 root-relative 值，供前端 action 状态和 UI 展示。
- `effectiveCwd` 是后端规范化后的绝对 WebContainer 路径，供前端执行层直接使用。
- 若担心前端契约过宽，也可以只下发 `cwd`，由前端用同一规则重新计算 `effectiveCwd`；但必须有测试保证两端一致。

前端类型需要扩展：

- `BoltChatProjectActionData.cwd`
- `ProjectActionEffect.shellAction.cwd`
- `ActionCallbackData.action.cwd`
- `ShellAction` / `StartAction` 类型

前端执行层最终仍以 wrapper 方式执行：

```bash
cd /home/project/packages/web && npm install
```

这意味着即使模型提供了 `cwd`，命令字符串本身也不应携带 `cd /project`。
同时，P1 正常事件应稳定下发 `effectiveCwd`；前端对缺省 `effectiveCwd` 的回退只用于兼容 P0/T02 期间的旧事件，不作为最终契约常态。

## 5. 两个方案的差异

| 维度 | 优先级最高方案 | 最终方案 |
|---|---|---|
| 是否改 tool schema | 不改 | 改，给 `project_run_command` 增加可选 `cwd` |
| 模型输出要求 | 仍只要求 `command` | 推荐 `command + cwd` |
| 工作目录来源 | 从 command 中归一化，默认 `/home/project` | 优先结构化 `cwd`，兼容 inline cd 归一化 |
| 防 `/project` 能力 | 后端归一化 + 前端执行层强制 root | schema 引导 + 后端/前端双端规范化 |
| 适合落地时机 | 立即修 BUG-008 | P0 稳定后做长期契约 |
| 风险 | 命令字符串解析要控制范围 | schema hash、前后端 payload、测试 fixture 都会变化 |
| 对 BUG-003 的价值 | 降低命令失败导致的 observation 噪声 | 让 tool-results 可携带更清晰的 cwd/command 诊断信息 |

## 6. 推荐落地顺序

1. 先落地 P0：后端 `project_run_command` 命令归一化与拒绝策略。
2. 同步落地前端执行层强制 `cd /home/project && ...`，并移除/收窄对错误 `cd` 目标的自动 `mkdir -p`。
3. 补 native-tools prompt cwd 辅助说明，但不把 prompt 作为验收条件。
4. 用 BUG-008 真实提示词做 Playwright 回归，确认不再出现 `/project`。
5. 再落地 P1：tool schema 增加 `cwd`，后端事件 payload 与前端 action 类型同步扩展。
6. P1 完成后更新 native tool schema 文档、fixture、schema hash 相关断言。
7. 最后把 BUG-003 的真实 observation 回归纳入同一条验收：命令成功/失败都必须形成稳定 tool-results POST，而不是静默等待超时。

## 7. 影响范围

### 7.1 后端

主要影响：

- `ProjectActionToolDescriptors`
  - P1 增加 `cwd` schema。
  - 更新 schema hash 相关测试。
- `NativeToolCallAdapter`
  - `convertRunCommand(...)` 接入命令工作目录治理。
  - 输出 normalized command，不再直接透传 raw command。
- `ProjectActionValidator`
  - 保留高风险命令校验。
  - 增加 cwd/path 越界错误码或委托新 policy。
- `ProjectActionStreamEventMapper`
  - P1 为 command payload 增加 `cwd` / `effectiveCwd`。
- `PromptTemplates`
  - 增加 `/home/project` 工作目录辅助说明。
- 相关 focused tests
  - `NativeToolCallAdapterTest`
  - `ProjectActionToolDescriptorsTest`
  - `NativeProjectActionEmitterTest`
  - 新增 command workdir policy 单测。

### 7.2 前端

主要影响：

- `bolt.diy/app/utils/constants.ts`
  - 继续以 `WORK_DIR=/home/project` 为唯一源。
- `bolt.diy/app/lib/runtime/bolt-chat-stream.ts`
  - P1 扩展 command event 数据类型。
- `bolt.diy/app/lib/runtime/project-action-event-v2.ts`
  - 聚合 command event 时保留 cwd。
- `bolt.diy/app/lib/hooks/project-action-effects.ts`
  - 转为 shell/start action 时传递 cwd。
- `bolt.diy/app/types/actions.ts`
  - ShellAction / StartAction 增加可选 cwd。
- `bolt.diy/app/lib/runtime/action-runner.ts`
  - shell/start 执行前统一计算 effective cwd 并包装命令。
  - 收窄 `#validateShellCommand(...)` 的自动 mkdir 行为。
- `bolt.diy/app/lib/runtime/react-tool-result-coordinator.ts`
  - tool-results 摘要建议携带 cwd/normalized command，便于定位 observation 闭环。

## 8. 验证要求

### 8.1 后端单元测试

至少覆盖：

| 输入 | 期望 |
|---|---|
| `npm install` | cwd 根目录，command 为 `npm install` |
| `cd /project && npm install` | 归一化为 `/home/project` 下执行 `npm install` |
| `cd /project/app && npm run dev` | 归一化为 `/home/project/app` 下执行 `npm run dev` |
| `cd /home/project && npm install` | 归一化为根目录下执行 `npm install` |
| `cd app && npm test` | 归一化为 `/home/project/app` 下执行 `npm test` |
| `cd /tmp && npm install` | 拒绝，输出 action.error |
| `cd ../x && npm install` | 拒绝，输出 action.error |
| `cd C:\project && npm install` | 拒绝，输出 action.error |
| `rm -rf /` | 继续被高风险命令策略拒绝 |

P1 额外覆盖：

- `{"command":"npm install","cwd":"packages/web"}` 可通过。
- `{"command":"npm install","cwd":"/home/project"}` 拒绝。
- `{"command":"npm install","cwd":"../web"}` 拒绝。
- `{"command":"cd app && npm install","cwd":"app"}` 可剥离 inline cd。
- `{"command":"cd api && npm install","cwd":"web"}` 拒绝冲突。

### 8.2 前端单元测试

至少覆盖：

1. shell action `npm install` 最终调用 `executeCommand(..., "cd /home/project && npm install", ...)`。
2. start action 同样强制在 `/home/project` 下执行。
3. `cd /project && npm install` 不会触发 `mkdir -p /project`。
4. P1 下 `cwd="packages/web"` 最终执行 `cd /home/project/packages/web && npm install`。
5. 越界 cwd 在前端执行层也会失败并形成 action failed 状态。
6. 命令失败时 `recordToolResultExecutionEvent(...)` 仍能产生 error tool-result，不因 cwd 失败静默丢失。

### 8.3 真实联调回归

使用当前 BUG-008 的真实路径：

1. 启动后端 `8080` 与前端 `5173`。
2. 新会话发送：“基于react构建一个简单的购物网站，不要超过5个文件”。
3. 至少连续 3 轮观察：
   - Network 中出现 `/api/chat`。
   - 进入 command 阶段时，不出现 `cd /project`。
   - Terminal 不出现 `mkdir: EACCES: permission denied, mkdir '/project'`。
   - Preview 不因 cwd 错误显示 `No preview available`。
   - 若命令失败，失败原因必须来自真实 install/start 问题，而不是 cwd 越界。
4. 对 BUG-003 联合观察：
   - 有执行型 project.action 后应发出 `/api/chat/runs/{runId}/tool-results`。
   - command success/error 都应回传 tool-result。
   - 不允许因 cwd 归一化失败造成无 POST 的等待超时。

## 9. 风险

1. 命令字符串解析过宽会误伤复杂 shell；P0 只应解析开头的简单 `cd <dir> && <rest>`。
2. 每次执行前强制 `cd /home/project` 会改变依赖交互式 shell 当前目录的历史行为；native ProjectAction 命令应视为独立动作，这个变化是可接受的。
3. P1 改 schema 会改变 native tool schema hash，需要同步测试与观测文档。
4. 后端和前端各自实现 cwd 规范化时可能出现差异；建议把规则写成小而明确的纯函数，并用相同用例覆盖。
5. `/project` 到 `/home/project` 的归一化只应作为模型误用别名处理，不能扩展为允许任意绝对路径别名。

## 10. 非目标

1. 不把 `/project` 创建为真实目录，也不引入 `/project -> /home/project` 的运行时文件系统兼容层。
2. 不允许访问 `/home/project` 之外的 WebContainer 或宿主路径。
3. 不用 prompt 替代后端/前端边界校验。
4. 不解决 BUG-003 的全部间歇性 `/tool-results` 丢失问题；本方案只要求 command cwd 治理不能制造新的 observation 超时，并为 BUG-003 提供更稳定的 command 执行结果回传。
5. 不重做审批 UX，不改变 shell/start 是否需要人工确认的产品策略。
6. 不恢复旧文本项目动作协议，也不增加兼容 fallback。

## 11. 收口判断

本方案完成后，应满足以下判断：

1. `project_run_command=cd /project && npm install` 不会再原样进入前端 shell。
2. 默认命令总是在 `/home/project` 下执行。
3. `/home/project` 外路径被明确拒绝并以 `action.error` 或前端 action failed 暴露。
4. P1 后模型可以通过结构化 `cwd` 表达子目录执行，但只能表达项目根内相对路径。
5. BUG-008 的真实 Playwright 回归不再出现 `/project` 权限错误。
6. BUG-003 联合回归中，command 执行成功或失败都能形成可观测 tool-result，避免 cwd 问题伪装成 observation timeout。
