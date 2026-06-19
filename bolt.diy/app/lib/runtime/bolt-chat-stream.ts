export type BoltChatStreamKnownEventName =
  | 'run.started'
  | 'run.completed'
  | 'run.failed'
  | 'agent.step.started'
  | 'agent.step.waiting_tool_results'
  | 'agent.step.tool_results_received'
  | 'agent.step.completed'
  | 'message.delta'
  | 'message.completed'
  | 'tool.call.started'
  | 'tool.call.delta'
  | 'tool.call.completed'
  | 'project.action.artifact.opened'
  | 'project.action.file.opened'
  | 'project.action.file.delta'
  | 'project.action.file.closed'
  | 'project.action.command.requested'
  | 'project.action.action.error';

export type BoltChatFinishReason = 'stop' | 'tool_calls' | 'length' | 'error' | 'cancelled' | string;

export interface BoltChatBaseData {
  protocolVersion: 2;
  traceId?: string;
  runId?: string;
}

export interface BoltChatRunData extends BoltChatBaseData {
  conversationId?: string;
  requestMessageId?: string;
  assistantMessageId?: string;
  provider?: string;
  model?: string;
  finishReason?: BoltChatFinishReason;
  usage?: Record<string, unknown>;
}

export interface BoltChatMessageDeltaData extends BoltChatBaseData {
  messageId: string;
  delta: string;
}

export interface BoltChatMessageCompletedData extends BoltChatBaseData {
  messageId: string;
  contentLength?: number;
  finishReason?: BoltChatFinishReason;
}

export interface BoltChatToolCallData extends BoltChatBaseData {
  toolCallId: string;
  toolName: string;
  status: string;
}

export interface BoltChatProjectActionData extends BoltChatBaseData {
  artifactId: string;
  actionId: string;
  sequence: number;
  title?: string;
  normalizedFilePath?: string;
  delta?: string;
  byteLength?: number;
  sha256?: string;
  command?: string;
  commandForEvent?: string;
  effectiveCwd?: string;
  originalCommand?: string;
  normalizedCommand?: string;
  requiresApproval?: boolean;
  riskLevel?: string;
}

export interface BoltChatAgentStepData extends BoltChatBaseData {
  stepIndex: number;
  stepStatus: 'CREATED' | 'WAITING_FOR_OBSERVATION' | 'COMPLETED' | 'FAILED';
  toolCallCount?: number;
  stopReason?: string;
  failureCode?: string;
}

export interface BoltChatErrorData extends BoltChatBaseData {
  code: string;
  message: string;
  recoverable?: boolean;
  retryable?: boolean;
  actionId?: string;
}

export type BoltChatStreamEvent =
  | { event: 'run.started'; data: BoltChatRunData }
  | { event: 'run.completed'; data: BoltChatRunData }
  | { event: 'run.failed'; data: BoltChatErrorData }
  | { event: 'agent.step.started'; data: BoltChatAgentStepData }
  | { event: 'agent.step.waiting_tool_results'; data: BoltChatAgentStepData }
  | { event: 'agent.step.tool_results_received'; data: BoltChatAgentStepData }
  | { event: 'agent.step.completed'; data: BoltChatAgentStepData }
  | { event: 'message.delta'; data: BoltChatMessageDeltaData }
  | { event: 'message.completed'; data: BoltChatMessageCompletedData }
  | { event: 'tool.call.started'; data: BoltChatToolCallData }
  | { event: 'tool.call.delta'; data: BoltChatToolCallData }
  | { event: 'tool.call.completed'; data: BoltChatToolCallData }
  | { event: 'project.action.artifact.opened'; data: BoltChatProjectActionData }
  | { event: 'project.action.file.opened'; data: BoltChatProjectActionData }
  | { event: 'project.action.file.delta'; data: BoltChatProjectActionData }
  | { event: 'project.action.file.closed'; data: BoltChatProjectActionData }
  | { event: 'project.action.command.requested'; data: BoltChatProjectActionData }
  | { event: 'project.action.action.error'; data: BoltChatProjectActionData & BoltChatErrorData }
  | { event: string; data: Record<string, unknown>; unknown: true };

export interface BoltChatAssistantMessageState {
  id: string;
  content: string;
  completed: boolean;
  finishReason?: BoltChatFinishReason;
}

export interface BoltChatStreamState {
  isLoading: boolean;
  runId?: string;
  conversationId?: string;
  assistantMessageId?: string;
  messages: BoltChatAssistantMessageState[];
  error?: BoltChatErrorData;
  usage?: Record<string, unknown>;
  ignoredUnknownEvents: string[];
}

export type BoltChatAgentStepEvent = Extract<BoltChatStreamEvent, { event: `agent.step.${string}` }>;

const KNOWN_EVENTS = new Set<string>([
  'run.started',
  'run.completed',
  'run.failed',
  'agent.step.started',
  'agent.step.waiting_tool_results',
  'agent.step.tool_results_received',
  'agent.step.completed',
  'message.delta',
  'message.completed',
  'tool.call.started',
  'tool.call.delta',
  'tool.call.completed',
  'project.action.artifact.opened',
  'project.action.file.opened',
  'project.action.file.delta',
  'project.action.file.closed',
  'project.action.command.requested',
  'project.action.action.error',
]);

export function createInitialBoltChatStreamState(): BoltChatStreamState {
  return {
    isLoading: false,
    messages: [],
    ignoredUnknownEvents: [],
  };
}

export class BoltChatSseParser {
  private buffer = '';

  push(chunk: string): BoltChatStreamEvent[] {
    this.buffer += chunk;
    const events: BoltChatStreamEvent[] = [];

    while (true) {
      const boundary = findFrameBoundary(this.buffer);

      if (!boundary) {
        break;
      }

      const frame = this.buffer.slice(0, boundary.index);
      this.buffer = this.buffer.slice(boundary.index + boundary.length);
      const event = parseSseFrame(frame);

      if (event) {
        events.push(event);
      }
    }

    return events;
  }

  flush(): BoltChatStreamEvent[] {
    const frame = this.buffer;
    this.buffer = '';
    const event = parseSseFrame(frame);

    return event ? [event] : [];
  }

  reset(): void {
    this.buffer = '';
  }
}

export function parseBoltChatSseText(text: string): BoltChatStreamEvent[] {
  const parser = new BoltChatSseParser();
  return [...parser.push(text), ...parser.flush()];
}

export function toSseText(events: Array<{ event: string; data: unknown }>): string {
  return events.map((item) => `event: ${item.event}\ndata: ${JSON.stringify(item.data)}\n\n`).join('');
}

export function parseBoltChatJsonl(text: string): BoltChatStreamEvent[] {
  return text
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
    .map((line) => normalizeEvent(JSON.parse(line)));
}

export function reduceBoltChatStreamEvent(
  state: BoltChatStreamState,
  item: BoltChatStreamEvent,
): BoltChatStreamState {
  if ('unknown' in item && item.unknown) {
    return {
      ...state,
      ignoredUnknownEvents: [...state.ignoredUnknownEvents, item.event],
    };
  }

  switch (item.event) {
    case 'run.started': {
      const data = item.data as BoltChatRunData;
      return {
        ...state,
        isLoading: true,
        runId: data.runId ?? state.runId,
        conversationId: data.conversationId ?? state.conversationId,
        assistantMessageId: data.assistantMessageId ?? state.assistantMessageId,
        error: undefined,
      };
    }
    case 'message.delta':
      return appendMessageDelta(state, item.data as BoltChatMessageDeltaData);
    case 'message.completed':
      return completeMessage(state, item.data as BoltChatMessageCompletedData);
    case 'run.completed': {
      const data = item.data as BoltChatRunData;
      return {
        ...state,
        isLoading: false,
        runId: data.runId ?? state.runId,
        usage: data.usage ?? state.usage,
      };
    }
    case 'run.failed': {
      const data = item.data as BoltChatErrorData;
      return {
        ...state,
        isLoading: false,
        runId: data.runId ?? state.runId,
        error: data,
      };
    }
    default:
      return state;
  }
}

export function reduceBoltChatStreamEvents(events: BoltChatStreamEvent[]): BoltChatStreamState {
  return events.reduce(reduceBoltChatStreamEvent, createInitialBoltChatStreamState());
}

export function isProjectActionStreamEvent(
  item: BoltChatStreamEvent,
): item is Extract<BoltChatStreamEvent, { event: `project.action.${string}` }> {
  return item.event.startsWith('project.action.') && !('unknown' in item);
}

function appendMessageDelta(state: BoltChatStreamState, data: BoltChatMessageDeltaData): BoltChatStreamState {
  const index = state.messages.findIndex((message) => message.id === data.messageId);

  if (index === -1) {
    return {
      ...state,
      messages: [...state.messages, { id: data.messageId, content: data.delta, completed: false }],
    };
  }

  const messages = [...state.messages];
  messages[index] = {
    ...messages[index],
    content: messages[index].content + data.delta,
  };

  return { ...state, messages };
}

function completeMessage(state: BoltChatStreamState, data: BoltChatMessageCompletedData): BoltChatStreamState {
  const index = state.messages.findIndex((message) => message.id === data.messageId);

  if (index === -1) {
    return {
      ...state,
      messages: [
        ...state.messages,
        { id: data.messageId, content: '', completed: true, finishReason: data.finishReason },
      ],
    };
  }

  const messages = [...state.messages];
  messages[index] = {
    ...messages[index],
    completed: true,
    finishReason: data.finishReason,
  };

  return { ...state, messages };
}

function normalizeEvent(value: unknown): BoltChatStreamEvent {
  if (!value || typeof value !== 'object') {
    return { event: 'unknown.invalid', data: {}, unknown: true };
  }

  const record = value as { event?: unknown; data?: unknown };
  const event = typeof record.event === 'string' && record.event.length > 0 ? record.event : 'message.delta';
  const data = record.data && typeof record.data === 'object' && !Array.isArray(record.data) ? record.data : {};

  if (!KNOWN_EVENTS.has(event)) {
    return { event, data: data as Record<string, unknown>, unknown: true };
  }

  return { event, data } as BoltChatStreamEvent;
}

function parseSseFrame(frame: string): BoltChatStreamEvent | undefined {
  const lines = frame.split(/\r?\n/);
  let eventName = 'message';
  const dataLines: string[] = [];

  for (const line of lines) {
    if (!line || line.startsWith(':')) {
      continue;
    }

    if (line.startsWith('event:')) {
      eventName = line.slice('event:'.length).trim();
    } else if (line.startsWith('data:')) {
      dataLines.push(line.slice('data:'.length).trimStart());
    }
  }

  if (dataLines.length === 0) {
    return undefined;
  }

  try {
    return normalizeEvent({ event: eventName, data: JSON.parse(dataLines.join('\n')) });
  } catch {
    return { event: eventName, data: {}, unknown: true };
  }
}

function findFrameBoundary(text: string): { index: number; length: number } | undefined {
  const lf = text.indexOf('\n\n');
  const crlf = text.indexOf('\r\n\r\n');

  if (lf === -1 && crlf === -1) {
    return undefined;
  }

  if (lf === -1) {
    return { index: crlf, length: 4 };
  }

  if (crlf === -1) {
    return { index: lf, length: 2 };
  }

  return lf < crlf ? { index: lf, length: 2 } : { index: crlf, length: 4 };
}
