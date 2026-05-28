/*
 * ProjectAction v1 typed event 类型定义与聚合器。
 *
 * 契约来源：docs/结构化项目动作协议任务包/02-兼容契约索引.md 第 3 / 6 节。
 * 仅消费 `type === 'projectAction'` 且 `version === 1` 的 data part，按
 * `runId + artifactId + actionId + sequence` 去重，聚合 file.open/delta/close
 * 成一次累计的 file 写入；artifact.open/close、shell.action、start.action、
 * action.error 全部按 ProjectActionEffect 单独输出，由 useProjectActionEvents 负责
 * 路由到 workbenchStore / ActionRunner。
 *
 * 注意：
 *  - 本期禁止在前端做路径 / 字节 / 高风险命令等 ad-hoc 校验，相关守门交由 T04
 *    新增的 ProjectAction 校验器在后端完成；这里只做防御性消费。
 *  - 不得在 workbenchStore 暴露新的公开字段，所以聚合状态完全收敛在本类实例
 *    内部；hook 负责持有实例。
 */

export const PROJECT_ACTION_TYPE = 'projectAction' as const;
export const PROJECT_ACTION_VERSION = 1 as const;

export type ProjectActionEventName =
  | 'artifact.open'
  | 'artifact.close'
  | 'file.open'
  | 'file.delta'
  | 'file.close'
  | 'shell.action'
  | 'start.action'
  | 'action.error';

export interface ProjectActionEvent {
  type: typeof PROJECT_ACTION_TYPE;
  version: typeof PROJECT_ACTION_VERSION;
  runId: string;
  artifactId: string;
  actionId: string;
  sequence: number;
  event: ProjectActionEventName;
  payload: Record<string, unknown>;
}

/**
 * 严格按 02-兼容契约索引.md 第 3 节做最小字段校验。
 * 字段缺失 / 类型不符的事件一律视为非 projectAction，返回 false 让 hook 跳过。
 */
export function isProjectActionEvent(value: unknown): value is ProjectActionEvent {
  if (!value || typeof value !== 'object') {
    return false;
  }

  const v = value as Record<string, unknown>;

  if (v.type !== PROJECT_ACTION_TYPE) {
    return false;
  }

  if (v.version !== PROJECT_ACTION_VERSION) {
    return false;
  }

  if (typeof v.runId !== 'string' || v.runId.length === 0) {
    return false;
  }

  if (typeof v.artifactId !== 'string' || v.artifactId.length === 0) {
    return false;
  }

  if (typeof v.actionId !== 'string' || v.actionId.length === 0) {
    return false;
  }

  if (typeof v.sequence !== 'number' || !Number.isFinite(v.sequence)) {
    return false;
  }

  if (typeof v.event !== 'string') {
    return false;
  }

  if (!v.payload || typeof v.payload !== 'object') {
    return false;
  }

  return true;
}

/** 聚合器输出的副作用，由 useProjectActionEvents 转交给 workbenchStore。 */
export type ProjectActionEffect =
  | { kind: 'artifactOpen'; runId: string; artifactId: string; title: string }
  | { kind: 'artifactClose'; runId: string; artifactId: string }
  | {
      kind: 'fileOpen';
      runId: string;
      artifactId: string;
      actionId: string;
      filePath: string;
      status?: 'pending' | 'running';
    }
  | {
      kind: 'fileStream';
      runId: string;
      artifactId: string;
      actionId: string;
      filePath: string;
      content: string;
    }
  | {
      kind: 'fileClose';
      runId: string;
      artifactId: string;
      actionId: string;
      filePath: string;
      content: string;
      byteLength: number;
    }
  | {
      kind: 'shellAction';
      runId: string;
      artifactId: string;
      actionId: string;
      command: string;
      requiresApproval: boolean;
    }
  | {
      kind: 'startAction';
      runId: string;
      artifactId: string;
      actionId: string;
      command: string;
      requiresApproval: boolean;
    }
  | { kind: 'actionError'; runId: string; artifactId: string; actionId: string; code: string; message: string };

interface FileAggregationState {
  filePath: string;
  content: string;
  closed: boolean;
}

/**
 * 单一 run 内的 projectAction 聚合状态机。
 *
 * 设计要点：
 *  - 去重键：`runId::artifactId::actionId::sequence`，单调递增 sequence 保证乱序 /
 *    chatData 重放只触发一次副作用（契约第 6 节去重 key）。
 *  - 文件聚合键：`runId::artifactId::actionId`，file.delta 累积进 content，
 *    file.close 时输出最终内容；缺少 file.open / file.close 也不抛错，仅忽略对应 effect。
 *  - artifact.open / close 各自单独去重，避免重复 addArtifact / updateArtifact。
 *  - 未知 event 不抛错，便于后端在不破坏前端的前提下扩展事件类型。
 */
export class ProjectActionAggregator {
  private readonly seen = new Set<string>();
  private readonly files = new Map<string, FileAggregationState>();
  private readonly artifactsOpened = new Set<string>();
  private readonly artifactsClosed = new Set<string>();

  reset(): void {
    this.seen.clear();
    this.files.clear();
    this.artifactsOpened.clear();
    this.artifactsClosed.clear();
  }

  private dedupKey(ev: Pick<ProjectActionEvent, 'runId' | 'artifactId' | 'actionId' | 'sequence'>): string {
    return `${ev.runId}::${ev.artifactId}::${ev.actionId}::${ev.sequence}`;
  }

  private fileKey(ev: Pick<ProjectActionEvent, 'runId' | 'artifactId' | 'actionId'>): string {
    return `${ev.runId}::${ev.artifactId}::${ev.actionId}`;
  }

  private artifactKey(ev: Pick<ProjectActionEvent, 'runId' | 'artifactId'>): string {
    return `${ev.runId}::${ev.artifactId}`;
  }

  /**
   * 消费一个 projectAction 事件，返回需要副作用执行的 effect 列表。
   * - 非 projectAction / 重复 sequence / 关键字段缺失：返回空数组，不抛错。
   * - file.close.payload.byteLength 在后端为 Long，这里按 number 处理；缺省取累积内容 UTF-8 长度。
   */
  consume(raw: unknown): ProjectActionEffect[] {
    if (!isProjectActionEvent(raw)) {
      return [];
    }

    const ev = raw;
    const dedup = this.dedupKey(ev);

    if (this.seen.has(dedup)) {
      return [];
    }

    this.seen.add(dedup);

    try {
      switch (ev.event) {
        case 'artifact.open':
          return this.handleArtifactOpen(ev);
        case 'artifact.close':
          return this.handleArtifactClose(ev);
        case 'file.open':
          return this.handleFileOpen(ev);
        case 'file.delta':
          return this.handleFileDelta(ev);
        case 'file.close':
          return this.handleFileClose(ev);
        case 'shell.action':
          return this.handleCommandAction(ev, 'shellAction');
        case 'start.action':
          return this.handleCommandAction(ev, 'startAction');
        case 'action.error':
          return this.handleActionError(ev);
        default:
          // 未知 event：保留前向兼容，不抛错也不输出副作用
          return [];
      }
    } catch {
      // 单事件异常不应让整个面板崩溃
      return [];
    }
  }

  private handleArtifactOpen(ev: ProjectActionEvent): ProjectActionEffect[] {
    const key = this.artifactKey(ev);

    if (this.artifactsOpened.has(key)) {
      return [];
    }

    this.artifactsOpened.add(key);

    const title = typeof ev.payload.title === 'string' ? ev.payload.title : '';

    return [
      {
        kind: 'artifactOpen',
        runId: ev.runId,
        artifactId: ev.artifactId,
        title,
      },
    ];
  }

  private handleArtifactClose(ev: ProjectActionEvent): ProjectActionEffect[] {
    const key = this.artifactKey(ev);

    if (this.artifactsClosed.has(key)) {
      return [];
    }

    this.artifactsClosed.add(key);

    return [
      {
        kind: 'artifactClose',
        runId: ev.runId,
        artifactId: ev.artifactId,
      },
    ];
  }

  private handleFileOpen(ev: ProjectActionEvent): ProjectActionEffect[] {
    const filePath = typeof ev.payload.filePath === 'string' ? ev.payload.filePath : '';

    if (!filePath) {
      return [];
    }

    const key = this.fileKey(ev);

    if (this.files.has(key)) {
      // 已经 open 过；按契约不重复发 effect
      return [];
    }

    this.files.set(key, { filePath, content: '', closed: false });

    return [
      {
        kind: 'fileOpen',
        runId: ev.runId,
        artifactId: ev.artifactId,
        actionId: ev.actionId,
        filePath,
      },
    ];
  }

  private handleFileDelta(ev: ProjectActionEvent): ProjectActionEffect[] {
    const key = this.fileKey(ev);
    const state = this.files.get(key);
    const delta = typeof ev.payload.contentDelta === 'string' ? ev.payload.contentDelta : '';

    if (!state || state.closed) {
      // 缺少 file.open 或在 close 之后到达的 delta：忽略，避免错位写入
      return [];
    }

    if (!delta) {
      return [];
    }

    state.content += delta;

    return [
      {
        kind: 'fileStream',
        runId: ev.runId,
        artifactId: ev.artifactId,
        actionId: ev.actionId,
        filePath: state.filePath,
        content: state.content,
      },
    ];
  }

  private handleFileClose(ev: ProjectActionEvent): ProjectActionEffect[] {
    const key = this.fileKey(ev);
    const state = this.files.get(key);

    if (!state || state.closed) {
      return [];
    }

    state.closed = true;

    const declaredByteLength = typeof ev.payload.byteLength === 'number' ? ev.payload.byteLength : undefined;
    const byteLength = declaredByteLength ?? utf8ByteLength(state.content);

    return [
      {
        kind: 'fileClose',
        runId: ev.runId,
        artifactId: ev.artifactId,
        actionId: ev.actionId,
        filePath: state.filePath,
        content: state.content,
        byteLength,
      },
    ];
  }

  private handleCommandAction(
    ev: ProjectActionEvent,
    kind: 'shellAction' | 'startAction',
  ): ProjectActionEffect[] {
    const command = typeof ev.payload.command === 'string' ? ev.payload.command : '';

    if (!command) {
      return [];
    }

    // 契约：shell.action 默认 requiresApproval=true；start.action 同理不主动放宽。
    const rawApproval = ev.payload.requiresApproval;
    const requiresApproval = rawApproval === false ? false : true;

    return [
      {
        kind,
        runId: ev.runId,
        artifactId: ev.artifactId,
        actionId: ev.actionId,
        command,
        requiresApproval,
      },
    ];
  }

  private handleActionError(ev: ProjectActionEvent): ProjectActionEffect[] {
    const code = typeof ev.payload.code === 'string' ? ev.payload.code : 'unknown';
    const message = typeof ev.payload.message === 'string' ? ev.payload.message : '';

    return [
      {
        kind: 'actionError',
        runId: ev.runId,
        artifactId: ev.artifactId,
        actionId: ev.actionId,
        code,
        message,
      },
    ];
  }
}

/** 计算字符串的 UTF-8 字节长度，作为 file.close.byteLength 缺省值的兜底。 */
function utf8ByteLength(text: string): number {
  // 浏览器与 Node 环境都可用 TextEncoder；缺失时退化到长度估算
  if (typeof TextEncoder !== 'undefined') {
    return new TextEncoder().encode(text).length;
  }

  let length = 0;

  for (let i = 0; i < text.length; i += 1) {
    const code = text.charCodeAt(i);

    if (code < 0x80) {
      length += 1;
    } else if (code < 0x800) {
      length += 2;
    } else if (code >= 0xd800 && code <= 0xdbff) {
      // surrogate pair => 4 字节
      length += 4;
      i += 1;
    } else {
      length += 3;
    }
  }

  return length;
}
