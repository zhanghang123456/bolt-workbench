---
name: todo-active-manager
description: “开始任务/开工/执行”时使用(用户明确提及或自行判断)。生成或更新 docs/archive/todos/active.md。
---

# 目标

将 `docs/archive/todos/active.md` 维护为唯一的当前任务面板，并在完成后正确归档。

## 必须行为
1. 在任务开始时创建或更新 `docs/archive/todos/active.md`。
2. 使用 Markdown 复选框格式编写 TODO：
   - 未完成：`- [ ]`
   - 已完成：`- [x]`
3. 按优先级或阶段分组任务（`P0`、`P1`、`P2`）。
4. 为关键任务添加可验证的验收标准（`AC`）,完成对AC的测试后才能算完成任务。
5. 在实现与验证完成后，立即将任务项标记为完成。
6. 当全部任务完成时归档 `active.md`：
   - 目标目录：`docs/archive/todos/archive/`
   - 文件名：`archive-yyyy-mm-dd.md`
   - 若同日多次归档：`archive-yyyy-mm-dd-2.md`、`-3.md` 等。
7. (可选) 范围/说明（2~5 行，说明本 TODO 覆盖什么、不覆盖什么）

## Active TODO 模板规则

- 可包含范围说明，明确覆盖与不覆盖项。
- 任务标题应保持动作导向，便于评审。
- AC 应可观察、可测试，避免含糊描述。
- 需要时补充最小化测试检查清单。

## 读取策略

- 仅在用户询问进度、下一步或 DoD 时读取 `docs/archive/todos/active.md`。

## 约束

- 当所有复选框完成后，不要让 `active.md` 处于未归档状态。
- 保持改动最小化，并聚焦当前请求。
