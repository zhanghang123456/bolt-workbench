import type { BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';
import type { ProjectActionEffect } from '~/lib/runtime/project-action-event';
import type { ToolRpcExecutionEvent } from '~/lib/runtime/tool-rpc/runtime-events';

const MAX_RUNS = 20;
const MAX_EVENTS_PER_RUN = 500;

export type ToolResultTraceEventName =
  | 'sse.event'
  | 'project_action.effect'
  | 'workbench.execution'
  | 'tool_rpc.progress'
  | 'tool_rpc.result'
  | 'tool_rpc.error'
  | 'run.reset';

export interface ToolResultTraceEvent {
  ts: number;
  isoTime: string;
  event: ToolResultTraceEventName;
  runId?: string;
  stepIndex?: number;
  actionId?: string;
  toolCallId?: string;
  submissionId?: string;
  data?: Record<string, unknown>;
}

interface ToolResultTraceDump {
  runId?: string;
  events: ToolResultTraceEvent[];
  summary: Record<string, unknown>;
}

interface WindowWithTrace extends Window {
  __boltToolResultTrace?: {
    get: (runId?: string) => ToolResultTraceDump | ToolResultTraceDump[];
    dump: (runId?: string) => ToolResultTraceDump | ToolResultTraceDump[];
    clear: (runId?: string) => void;
  };
}

class ToolResultTraceCollector {
  private readonly runs = new Map<string, ToolResultTraceEvent[]>();
  private readonly runOrder: string[] = [];
  private anonymousEvents: ToolResultTraceEvent[] = [];

  record(event: Omit<ToolResultTraceEvent, 'ts' | 'isoTime'>): void {
    const enriched: ToolResultTraceEvent = {
      ...event,
      ts: Date.now(),
      isoTime: new Date().toISOString(),
    };
    const runId = event.runId;

    if (!runId) {
      this.anonymousEvents = appendWithLimit(this.anonymousEvents, enriched, MAX_EVENTS_PER_RUN);
      return;
    }

    if (!this.runs.has(runId)) {
      this.runs.set(runId, []);
      this.runOrder.push(runId);
      this.trimRuns();
    }

    this.runs.set(runId, appendWithLimit(this.runs.get(runId) ?? [], enriched, MAX_EVENTS_PER_RUN));
  }

  get(runId?: string): ToolResultTraceDump | ToolResultTraceDump[] {
    if (runId) {
      return this.dumpForRun(runId);
    }

    const latestRunId = this.runOrder.at(-1);
    if (latestRunId) {
      return this.dumpForRun(latestRunId);
    }

    return {
      runId: undefined,
      events: [...this.anonymousEvents],
      summary: summarizeEvents(this.anonymousEvents),
    };
  }

  getAll(): ToolResultTraceDump[] {
    return this.runOrder.map((runId) => this.dumpForRun(runId));
  }

  clear(runId?: string): void {
    if (!runId) {
      this.runs.clear();
      this.runOrder.splice(0, this.runOrder.length);
      this.anonymousEvents = [];
      return;
    }

    this.runs.delete(runId);
    const index = this.runOrder.indexOf(runId);
    if (index >= 0) {
      this.runOrder.splice(index, 1);
    }
  }

  private dumpForRun(runId: string): ToolResultTraceDump {
    const events = [...(this.runs.get(runId) ?? [])];

    return {
      runId,
      events,
      summary: summarizeEvents(events),
    };
  }

  private trimRuns(): void {
    while (this.runOrder.length > MAX_RUNS) {
      const oldestRunId = this.runOrder.shift();
      if (oldestRunId) {
        this.runs.delete(oldestRunId);
      }
    }
  }
}

export const toolResultTrace = new ToolResultTraceCollector();

export function installToolResultTraceGlobal(): void {
  if (typeof window === 'undefined') {
    return;
  }

  const target = window as WindowWithTrace;

  if (target.__boltToolResultTrace) {
    return;
  }

  target.__boltToolResultTrace = {
    get(runId?: string) {
      return runId === '*' ? toolResultTrace.getAll() : toolResultTrace.get(runId);
    },
    dump(runId?: string) {
      const dump = runId === '*' ? toolResultTrace.getAll() : toolResultTrace.get(runId);
      printDump(dump);
      return dump;
    },
    clear(runId?: string) {
      toolResultTrace.clear(runId === '*' ? undefined : runId);
    },
  };
}

export function traceSseEvent(event: BoltChatStreamEvent): void {
  const data = event.data as Record<string, unknown>;
  const runId = typeof data.runId === 'string' ? data.runId : undefined;

  toolResultTrace.record({
    event: 'sse.event',
    runId,
    stepIndex: typeof data.stepIndex === 'number' ? data.stepIndex : undefined,
    actionId: typeof data.actionId === 'string' ? data.actionId : undefined,
    toolCallId: typeof data.toolCallId === 'string' ? data.toolCallId : undefined,
    data: compactRecord({
      event: event.event,
      toolName: data.toolName,
      status: data.status,
      toolCallCount: data.toolCallCount,
      stepStatus: data.stepStatus,
      stopReason: data.stopReason,
      failureCode: data.failureCode,
      code: data.code,
      message: data.message,
      finishReason: data.finishReason,
      contentLength: data.contentLength,
    }),
  });
}

export function traceProjectActionEffect(effect: ProjectActionEffect): void {
  toolResultTrace.record({
    event: 'project_action.effect',
    runId: effect.runId,
    actionId: 'actionId' in effect ? effect.actionId : undefined,
    data: compactRecord({
      kind: effect.kind,
      artifactId: effect.artifactId,
      filePath: 'filePath' in effect ? effect.filePath : undefined,
      command: 'command' in effect ? effect.command : undefined,
      code: 'code' in effect ? effect.code : undefined,
      message: 'message' in effect ? effect.message : undefined,
      byteLength: 'byteLength' in effect ? effect.byteLength : undefined,
    }),
  });
}

export function traceExecutionEvent(event: ToolRpcExecutionEvent): void {
  toolResultTrace.record({
    event: 'workbench.execution',
    runId: event.runId,
    stepIndex: event.stepIndex,
    actionId: event.commandId,
    toolCallId: event.toolCallId,
    data: compactRecord({
      toolName: event.toolName,
      status: event.status,
      filePath: event.filePath,
      command: event.command,
      byteLength: event.byteLength,
      sha256: event.sha256,
      error: event.error,
      exitCode: event.commandPreview?.exitCode,
      stdoutTail: event.commandPreview?.stdoutTail,
      stderrTail: event.commandPreview?.stderrTail,
      truncated: event.commandPreview?.truncated,
    }),
  });
}

export function traceToolRpcProgress(input: {
  runId: string;
  stepIndex: number;
  commandId: string;
  toolCallId: string;
  toolName: string;
  stream: string;
  sequence: number;
  delta: string;
}): void {
  toolResultTrace.record({
    event: 'tool_rpc.progress',
    runId: input.runId,
    stepIndex: input.stepIndex,
    actionId: input.commandId,
    toolCallId: input.toolCallId,
    data: compactRecord({
      toolName: input.toolName,
      stream: input.stream,
      sequence: input.sequence,
      deltaChars: input.delta.length,
    }),
  });
}

export function traceToolRpcResult(input: {
  runId: string;
  stepIndex: number;
  commandId: string;
  toolCallId: string;
  toolName: string;
  status: string;
  summary: string;
}): void {
  toolResultTrace.record({
    event: 'tool_rpc.result',
    runId: input.runId,
    stepIndex: input.stepIndex,
    actionId: input.commandId,
    toolCallId: input.toolCallId,
    data: compactRecord({
      toolName: input.toolName,
      status: input.status,
      summary: input.summary,
    }),
  });
}

export function traceToolRpcError(input: {
  runId: string;
  stepIndex: number;
  commandId: string;
  toolCallId: string;
  toolName: string;
  errorCode?: string;
  message: string;
}): void {
  toolResultTrace.record({
    event: 'tool_rpc.error',
    runId: input.runId,
    stepIndex: input.stepIndex,
    actionId: input.commandId,
    toolCallId: input.toolCallId,
    data: compactRecord({
      toolName: input.toolName,
      errorCode: input.errorCode,
      message: input.message,
    }),
  });
}

// 兼容旧 coordinator 的残留引用；agent 主链已不再使用这些事件。
export function traceCoordinatorDecision(_input: {
  runId?: string;
  stepIndex?: number;
  actionId?: string;
  submissionId?: string;
  reason: string;
  data?: Record<string, unknown>;
}): void {}

export function traceToolResultsPostStarted(_submission: {
  runId: string;
  body: {
    stepIndex: number;
    submissionId: string;
  };
}): void {}

export function traceToolResultsPostCompleted(_input: {
  runId: string;
  stepIndex: number;
  submissionId: string;
  status: number;
}): void {}

export function traceToolResultsPostFailed(_input: {
  runId: string;
  stepIndex: number;
  submissionId: string;
  status?: number;
  responseText?: string;
  error?: unknown;
}): void {}

function appendWithLimit<T>(items: T[], next: T, limit: number): T[] {
  const appended = [...items, next];

  if (appended.length <= limit) {
    return appended;
  }

  return appended.slice(appended.length - limit);
}

function compactRecord(record: Record<string, unknown>): Record<string, unknown> {
  return Object.fromEntries(Object.entries(record).filter(([, value]) => value !== undefined));
}

function summarizeEvents(events: ToolResultTraceEvent[]): Record<string, unknown> {
  const byName = countBy(events.map((item) => item.event));
  const sseByName = countBy(
    events
      .filter((item) => item.event === 'sse.event')
      .map((item) => String(item.data?.event ?? 'unknown')),
  );
  const projectActionErrors = events
    .filter((item) => item.event === 'sse.event' && item.data?.event === 'project.action.action.error')
    .map((item) => compactRecord({
      actionId: item.actionId,
      code: item.data?.code,
      message: item.data?.message,
    }));
  const toolRpcErrors = events
    .filter((item) => item.event === 'tool_rpc.error')
    .map((item) => compactRecord({
      stepIndex: item.stepIndex,
      commandId: item.actionId,
      toolCallId: item.toolCallId,
      errorCode: item.data?.errorCode,
      message: item.data?.message,
    }));

  return compactRecord({
    eventCount: events.length,
    byName,
    sseByName,
    projectActionErrors,
    toolRpcErrors,
    firstEventAt: events[0]?.isoTime,
    lastEventAt: events.at(-1)?.isoTime,
  });
}

function countBy(values: string[]): Record<string, number> {
  return values.reduce<Record<string, number>>((counts, value) => {
    counts[value] = (counts[value] ?? 0) + 1;
    return counts;
  }, {});
}

function printDump(dump: ToolResultTraceDump | ToolResultTraceDump[]): void {
  if (Array.isArray(dump)) {
    console.groupCollapsed(`[BoltToolResultTrace] ${dump.length} runs`);
    for (const item of dump) {
      printDump(item);
    }
    console.groupEnd();
    return;
  }

  console.groupCollapsed(`[BoltToolResultTrace] runId=${dump.runId ?? 'anonymous'} events=${dump.events.length}`);
  console.log('summary', dump.summary);
  console.table(dump.events.map((event) => ({
    time: event.isoTime,
    event: event.event,
    runId: event.runId,
    stepIndex: event.stepIndex,
    actionId: event.actionId,
    toolCallId: event.toolCallId,
    submissionId: event.submissionId,
    detail: JSON.stringify(event.data ?? {}),
  })));
  console.log('events', dump.events);
  console.groupEnd();
}
