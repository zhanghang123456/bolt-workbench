import type { BoltChatProjectActionData, BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';
import type { ProjectActionEffect } from '~/lib/runtime/project-action-event';

interface FileAggregationState {
  filePath: string;
  content: string;
  closed: boolean;
  running: boolean;
  closeEmitted: boolean;
  byteLength?: number;
}

interface ArtifactAggregationState {
  activeFileKey?: string;
  fileOrder: string[];
}

export class ProjectActionV2Aggregator {
  private readonly seen = new Set<string>();
  private readonly files = new Map<string, FileAggregationState>();
  private readonly artifactStates = new Map<string, ArtifactAggregationState>();
  private readonly artifactsOpened = new Set<string>();

  reset(): void {
    this.seen.clear();
    this.files.clear();
    this.artifactStates.clear();
    this.artifactsOpened.clear();
  }

  consume(event: BoltChatStreamEvent): ProjectActionEffect[] {
    if (!event.event.startsWith('project.action.') || 'unknown' in event) {
      return [];
    }

    const data = event.data as Partial<BoltChatProjectActionData>;

    if (!hasProjectActionIdentity(data)) {
      return [];
    }

    const dedup = `${data.runId}::${data.artifactId}::${data.actionId}::${data.sequence}`;

    if (this.seen.has(dedup)) {
      return [];
    }

    this.seen.add(dedup);

    try {
      switch (event.event) {
        case 'project.action.artifact.opened':
          return this.handleArtifactOpened(data);
        case 'project.action.file.opened':
          return this.handleFileOpened(data);
        case 'project.action.file.delta':
          return this.handleFileDelta(data);
        case 'project.action.file.closed':
          return this.handleFileClosed(data);
        case 'project.action.command.requested':
          return this.handleCommandRequested(data);
        default:
          return [];
      }
    } catch {
      return [];
    }
  }

  private handleArtifactOpened(data: RequiredProjectActionIdentity): ProjectActionEffect[] {
    const key = `${data.runId}::${data.artifactId}`;

    if (this.artifactsOpened.has(key)) {
      return [];
    }

    this.artifactsOpened.add(key);

    return [
      {
        kind: 'artifactOpen',
        runId: data.runId,
        artifactId: data.artifactId,
        title: typeof data.title === 'string' ? data.title : '',
      },
    ];
  }

  private handleFileOpened(data: RequiredProjectActionIdentity): ProjectActionEffect[] {
    if (typeof data.normalizedFilePath !== 'string' || data.normalizedFilePath.length === 0) {
      return [];
    }

    const key = this.fileKey(data);

    if (this.files.has(key)) {
      return [];
    }

    const artifact = this.ensureArtifactState(data);
    const shouldRun = !artifact.activeFileKey;

    this.files.set(key, {
      filePath: data.normalizedFilePath,
      content: '',
      closed: false,
      running: shouldRun,
      closeEmitted: false,
    });
    artifact.fileOrder.push(key);

    if (shouldRun) {
      artifact.activeFileKey = key;
    }

    return [
      {
        kind: 'fileOpen',
        runId: data.runId,
        artifactId: data.artifactId,
        actionId: data.actionId,
        filePath: data.normalizedFilePath,
        status: shouldRun ? 'running' : 'pending',
      },
    ];
  }

  private handleFileDelta(data: RequiredProjectActionIdentity): ProjectActionEffect[] {
    const state = this.files.get(this.fileKey(data));

    if (!state || state.closed || typeof data.delta !== 'string' || data.delta.length === 0) {
      return [];
    }

    state.content += data.delta;

    if (this.ensureArtifactState(data).activeFileKey !== this.fileKey(data)) {
      return [];
    }

    return [
      {
        kind: 'fileStream',
        runId: data.runId,
        artifactId: data.artifactId,
        actionId: data.actionId,
        filePath: state.filePath,
        content: state.content,
      },
    ];
  }

  private handleFileClosed(data: RequiredProjectActionIdentity): ProjectActionEffect[] {
    const state = this.files.get(this.fileKey(data));

    if (!state || state.closeEmitted) {
      return [];
    }

    state.closed = true;
    state.byteLength = typeof data.byteLength === 'number' ? data.byteLength : utf8ByteLength(state.content);

    const artifact = this.ensureArtifactState(data);

    if (artifact.activeFileKey !== this.fileKey(data)) {
      return [];
    }

    const effects: ProjectActionEffect[] = [this.toFileCloseEffect(data, state)];
    state.closeEmitted = true;
    artifact.activeFileKey = undefined;
    effects.push(...this.promoteNextFile(data));

    return effects;
  }

  private handleCommandRequested(data: RequiredProjectActionIdentity): ProjectActionEffect[] {
    const command = this.resolveCommand(data);

    if (!command) {
      return [];
    }

    return [
      {
        kind: 'shellAction',
        runId: data.runId,
        artifactId: data.artifactId,
        actionId: data.actionId,
        command,
        requiresApproval: data.requiresApproval !== false,
      },
    ];
  }

  private resolveCommand(data: RequiredProjectActionIdentity): string {
    if (typeof data.commandForEvent === 'string' && data.commandForEvent.length > 0) {
      return data.commandForEvent;
    }
    if (typeof data.command === 'string' && data.command.length > 0) {
      return data.command;
    }
    return '';
  }

  private fileKey(data: Pick<RequiredProjectActionIdentity, 'runId' | 'artifactId' | 'actionId'>): string {
    return `${data.runId}::${data.artifactId}::${data.actionId}`;
  }

  private artifactKey(data: Pick<RequiredProjectActionIdentity, 'runId' | 'artifactId'>): string {
    return `${data.runId}::${data.artifactId}`;
  }

  private ensureArtifactState(data: Pick<RequiredProjectActionIdentity, 'runId' | 'artifactId'>): ArtifactAggregationState {
    const key = this.artifactKey(data);
    const existing = this.artifactStates.get(key);

    if (existing) {
      return existing;
    }

    const created: ArtifactAggregationState = { fileOrder: [] };
    this.artifactStates.set(key, created);

    return created;
  }

  /**
   * 前端兜底顺序状态机：只推进一个 active file，已提前到达的 delta/close 保持 pending。
   */
  private promoteNextFile(data: RequiredProjectActionIdentity): ProjectActionEffect[] {
    const artifact = this.ensureArtifactState(data);
    const effects: ProjectActionEffect[] = [];

    for (const key of artifact.fileOrder) {
      const state = this.files.get(key);

      if (!state || state.closeEmitted) {
        continue;
      }

      artifact.activeFileKey = key;

      if (!state.running) {
        state.running = true;

        if (state.content.length > 0) {
          effects.push(this.toFileStreamEffect(data, key, state));
        }
      }

      if (!state.closed) {
        break;
      }

      effects.push(this.toFileCloseEffect(data, state, key));
      state.closeEmitted = true;
      artifact.activeFileKey = undefined;
    }

    return effects;
  }

  private toFileStreamEffect(
    data: RequiredProjectActionIdentity,
    key: string,
    state: FileAggregationState,
  ): Extract<ProjectActionEffect, { kind: 'fileStream' }> {
    return {
      kind: 'fileStream',
      runId: data.runId,
      artifactId: data.artifactId,
      actionId: actionIdFromFileKey(key),
      filePath: state.filePath,
      content: state.content,
    };
  }

  private toFileCloseEffect(
    data: RequiredProjectActionIdentity,
    state: FileAggregationState,
    key = this.fileKey(data),
  ): Extract<ProjectActionEffect, { kind: 'fileClose' }> {
    return {
      kind: 'fileClose',
      runId: data.runId,
      artifactId: data.artifactId,
      actionId: actionIdFromFileKey(key),
      filePath: state.filePath,
      content: state.content,
      byteLength: state.byteLength ?? utf8ByteLength(state.content),
    };
  }
}

function actionIdFromFileKey(key: string): string {
  return key.split('::').at(-1) ?? key;
}

type RequiredProjectActionIdentity = BoltChatProjectActionData & {
  runId: string;
  artifactId: string;
  actionId: string;
  sequence: number;
};

function hasProjectActionIdentity(data: Partial<BoltChatProjectActionData>): data is RequiredProjectActionIdentity {
  return (
    typeof data.runId === 'string' &&
    data.runId.length > 0 &&
    typeof data.artifactId === 'string' &&
    data.artifactId.length > 0 &&
    typeof data.actionId === 'string' &&
    data.actionId.length > 0 &&
    typeof data.sequence === 'number' &&
    Number.isFinite(data.sequence)
  );
}

function utf8ByteLength(text: string): number {
  if (typeof TextEncoder !== 'undefined') {
    return new TextEncoder().encode(text).length;
  }

  return text.length;
}
