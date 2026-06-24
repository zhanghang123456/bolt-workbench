import type { BoltChatAgentStepData, BoltChatAgentStepEvent, BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';

export interface ToolExecutionCommandPreview {
  stdoutTail?: string;
  stderrTail?: string;
  truncated?: boolean;
  exitCode?: number;
}

export interface ToolExecutionEvent {
  runId: string;
  stepIndex: number;
  commandId: string;
  toolCallId: string;
  toolName: string;
  status: 'pending' | 'running' | 'complete' | 'failed' | 'aborted';
  filePath?: string;
  byteLength?: number;
  sha256?: string;
  command?: string;
  error?: string;
  commandPreview?: ToolExecutionCommandPreview;
}

export interface ToolProgressNotification {
  params: {
    commandId: string;
    runId: string;
    stepIndex: number;
    toolCallId: string;
    toolName: string;
    stream: string;
    sequence: number;
    delta?: string;
  };
}

export interface ToolResultEnvelope {
  result: {
    commandId: string;
    runId: string;
    stepIndex: number;
    toolCallId: string;
    toolName: string;
    status: string;
    summary?: string;
  };
}

export interface ToolErrorEnvelope {
  error: {
    message: string;
    data?: {
      commandId?: string;
      runId?: string;
      stepIndex?: number;
      toolCallId?: string;
      toolName?: string;
      errorCode?: string;
      summary?: string;
    };
  };
}

export interface AgentToolExecutionLine {
  commandId: string;
  toolCallId: string;
  toolName: string;
  status: 'pending' | 'running' | 'complete' | 'failed' | 'aborted';
  summary?: string;
  error?: string;
  progress?: string;
}

export interface AgentStepViewState {
  stepIndex: number;
  stepStatus: 'CREATED' | 'WAITING_FOR_OBSERVATION' | 'COMPLETED' | 'FAILED';
  assistantDecision: string;
  tools: AgentToolExecutionLine[];
  stopReason?: string;
}

export interface AgentRunViewState {
  runId?: string;
  statusLabel: '执行中' | '执行完毕';
  autoExpanded: boolean;
  steps: AgentStepViewState[];
}

export function reduceAgentRunViewState(
  current: AgentRunViewState,
  event: BoltChatStreamEvent,
): AgentRunViewState {
  if (isAgentStepEvent(event)) {
    const data = event.data;
    const existingStep = current.steps.find((step) => step.stepIndex === data.stepIndex);
    const steps = existingStep
      ? current.steps.map((step) => (step.stepIndex === data.stepIndex ? updateStep(step, data) : step))
      : [...current.steps, createStep(data)];

    return {
      runId: data.runId ?? current.runId,
      statusLabel: '执行中',
      autoExpanded: true,
      steps,
    };
  }

  if (event.event === 'message.delta') {
    const activeStep = [...current.steps].reverse().find((step) => step.stepStatus !== 'COMPLETED' && step.stepStatus !== 'FAILED');

    if (!activeStep) {
      return current;
    }

    return {
      ...current,
      steps: current.steps.map((step) =>
        step.stepIndex === activeStep.stepIndex
          ? { ...step, assistantDecision: `${step.assistantDecision}${event.data.delta ?? ''}` }
          : step,
      ),
    };
  }

  if (event.event === 'tool.call.started') {
    const activeStep = [...current.steps].reverse().find((step) => step.stepStatus !== 'COMPLETED' && step.stepStatus !== 'FAILED');

    if (!activeStep) {
      return current;
    }

    return {
      ...current,
      steps: current.steps.map((step) =>
        step.stepIndex === activeStep.stepIndex
          ? {
              ...step,
              tools: upsertTool(step.tools, {
                commandId: String(event.data.toolCallId),
                toolCallId: String(event.data.toolCallId),
                toolName: String(event.data.toolName),
                status: 'pending',
              }),
            }
          : step,
      ),
    };
  }

  if (event.event === 'run.completed' || event.event === 'run.failed') {
    return { ...current, statusLabel: '执行完毕' };
  }

  return current;
}

export function createInitialAgentRunViewState(): AgentRunViewState {
  return {
    statusLabel: '执行中',
    autoExpanded: false,
    steps: [],
  };
}

export function applyExecutionEventToAgentRunViewState(
  current: AgentRunViewState,
  event: ToolExecutionEvent,
): AgentRunViewState {
  const activeStep = [...current.steps]
    .reverse()
    .find((step) => step.stepStatus === 'CREATED' || step.stepStatus === 'WAITING_FOR_OBSERVATION');

  if (!activeStep) {
    return current;
  }

  return {
    ...current,
    steps: current.steps.map((step) =>
      step.stepIndex === activeStep.stepIndex
        ? {
            ...step,
            tools: upsertTool(step.tools, {
              commandId: event.commandId,
              toolCallId: event.toolCallId,
              toolName: event.toolName,
              status: mapExecutionStatus(event.status),
              summary: buildExecutionSummary(event),
              error: event.error,
            }),
          }
        : step,
    ),
  };
}

export function applyToolProgressToAgentRunViewState(
  current: AgentRunViewState,
  progress: ToolProgressNotification,
): AgentRunViewState {
  return {
    ...current,
    steps: current.steps.map((step) =>
      step.stepIndex === progress.params.stepIndex
        ? {
            ...step,
            tools: upsertTool(step.tools, {
              commandId: progress.params.commandId,
              toolCallId: progress.params.toolCallId,
              toolName: progress.params.toolName,
              status: 'running',
              progress: appendProgress(
                step.tools.find((item) => item.commandId === progress.params.commandId)?.progress,
                progress.params.delta,
              ),
            }),
          }
        : step,
    ),
  };
}

export function applyToolResultToAgentRunViewState(
  current: AgentRunViewState,
  envelope: ToolResultEnvelope,
): AgentRunViewState {
  return {
    ...current,
    steps: current.steps.map((step) =>
      step.stepIndex === envelope.result.stepIndex
        ? {
            ...step,
            tools: upsertTool(step.tools, {
              commandId: envelope.result.commandId,
              toolCallId: envelope.result.toolCallId,
              toolName: envelope.result.toolName,
              status: 'complete',
              summary: envelope.result.summary,
            }),
          }
        : step,
    ),
  };
}

export function applyToolErrorToAgentRunViewState(
  current: AgentRunViewState,
  envelope: ToolErrorEnvelope,
): AgentRunViewState {
  const data = envelope.error.data;

  if (!data || typeof data.stepIndex !== 'number' || !data.commandId || !data.toolCallId || !data.toolName) {
    return current;
  }

  return {
    ...current,
    steps: current.steps.map((step) =>
      step.stepIndex === data.stepIndex
        ? {
            ...step,
            tools: upsertTool(step.tools, {
              commandId: String(data.commandId),
              toolCallId: String(data.toolCallId),
              toolName: String(data.toolName),
              status: 'failed',
              summary: data.summary ?? envelope.error.message,
              error: data.errorCode ?? envelope.error.message,
            }),
          }
        : step,
    ),
  };
}

function createStep(data: BoltChatAgentStepData): AgentStepViewState {
  return {
    stepIndex: data.stepIndex,
    stepStatus: data.stepStatus,
    assistantDecision: '',
    tools: [],
    stopReason: data.stopReason,
  };
}

function updateStep(step: AgentStepViewState, data: BoltChatAgentStepData): AgentStepViewState {
  return {
    ...step,
    stepStatus: data.stepStatus,
    stopReason: data.stopReason ?? step.stopReason,
  };
}

function upsertTool(tools: AgentToolExecutionLine[], tool: AgentToolExecutionLine): AgentToolExecutionLine[] {
  const existing = tools.find((item) => item.commandId === tool.commandId);

  if (!existing) {
    return [...tools, tool];
  }

  return tools.map((item) => (item.commandId === tool.commandId ? { ...item, ...tool } : item));
}

function mapExecutionStatus(status: ToolExecutionEvent['status']): AgentToolExecutionLine['status'] {
  switch (status) {
    case 'complete':
      return 'complete';
    case 'failed':
      return 'failed';
    case 'aborted':
      return 'aborted';
    case 'running':
      return 'running';
    case 'pending':
    default:
      return 'pending';
  }
}

function buildExecutionSummary(event: ToolExecutionEvent): string | undefined {
  if (event.toolName === 'project_write_file') {
    return event.filePath
      ? `写入 ${event.filePath}${typeof event.byteLength === 'number' ? ` (${event.byteLength} bytes)` : ''}`
      : undefined;
  }

  if (!event.command) {
    return undefined;
  }

  if (typeof event.commandPreview?.exitCode === 'number') {
    return `${String(event.command)} (exit ${String(event.commandPreview.exitCode)})`;
  }

  return String(event.command);
}

function appendProgress(previous: string | undefined, delta: string | undefined): string | undefined {
  if (!delta) {
    return previous;
  }

  const next = `${previous ?? ''}${delta}`;
  return next.length > 4096 ? next.slice(-4096) : next;
}

function isAgentStepEvent(event: BoltChatStreamEvent): event is BoltChatAgentStepEvent {
  return (
    event.event === 'agent.step.started' ||
    event.event === 'agent.step.waiting_tool_results' ||
    event.event === 'agent.step.tool_results_received' ||
    event.event === 'agent.step.completed'
  );
}
