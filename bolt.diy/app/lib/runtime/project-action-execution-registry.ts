/*
 * 跨 hook 的 structured projectAction execution registry。
 *
 * 用途：协调 useProjectActionEvents (structured 管线) 与 useMessageParser
 * (legacy `<boltArtifact>` 管线) 在同一 message 内对同一 action 不重复执行。
 *
 * 契约来源：docs/结构化项目动作协议任务包/02-兼容契约索引.md 第 6 节
 * 「执行优先级」与「约束」。
 *
 * 设计：
 *  - 不在 workbenchStore 上新增任何公开字段（本期禁），仅作为模块内部的封闭集合。
 *  - 由于 legacy parser 内部使用的 artifactId / actionId 是基于 messageId
 *    自增的字符串，与 structured 事件中后端下发的 artifactId / actionId 不同名，
 *    因此跨管线去重只能依赖 action 的「业务签名」：
 *      * file action  → `file::<filePath>`
 *      * shell action → `shell::<trimmed-command>`
 *      * start action → `start::<trimmed-command>`
 *  - 当 chatData 被清空（onFinish / onError 调用 setData(undefined|[])），
 *    useProjectActionEvents 会主动调用 resetStructuredActionRegistry()，避免
 *    跨 run 残留导致 legacy 被误抑制。
 *  - 仅做「已执行」标记，不做任何执行策略放宽；高风险命令的确认 / 拒绝仍由
 *    现有 ActionRunner / UI 策略负责。
 */

const executedFileSignatures = new Set<string>();
const executedShellSignatures = new Set<string>();
const executedStartSignatures = new Set<string>();

function fileSig(filePath: string): string {
  return `file::${filePath}`;
}

function shellSig(command: string): string {
  return `shell::${command.trim()}`;
}

function startSig(command: string): string {
  return `start::${command.trim()}`;
}

/** structured 管线在 workbenchStore.runAction 之后调用，登记已执行的 file action。 */
export function markStructuredFileExecuted(filePath: string): void {
  if (!filePath) {
    return;
  }

  executedFileSignatures.add(fileSig(filePath));
}

/** legacy useMessageParser 在 onActionOpen/Close/Stream 中调用，判断是否需要 no-op。 */
export function hasStructuredFileExecuted(filePath: string): boolean {
  if (!filePath) {
    return false;
  }

  return executedFileSignatures.has(fileSig(filePath));
}

export function markStructuredShellExecuted(command: string): void {
  if (!command) {
    return;
  }

  executedShellSignatures.add(shellSig(command));
}

export function hasStructuredShellExecuted(command: string): boolean {
  if (!command) {
    return false;
  }

  return executedShellSignatures.has(shellSig(command));
}

export function markStructuredStartExecuted(command: string): void {
  if (!command) {
    return;
  }

  executedStartSignatures.add(startSig(command));
}

export function hasStructuredStartExecuted(command: string): boolean {
  if (!command) {
    return false;
  }

  return executedStartSignatures.has(startSig(command));
}

/** chatData 清空 / run 结束时调用，清空 registry。 */
export function resetStructuredActionRegistry(): void {
  executedFileSignatures.clear();
  executedShellSignatures.clear();
  executedStartSignatures.clear();
}
