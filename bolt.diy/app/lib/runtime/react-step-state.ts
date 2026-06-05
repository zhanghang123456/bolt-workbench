import type { BoltChatAgentStepData, BoltChatAgentStepEvent, BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';
import type { ReactObservationExecutionEvent } from '~/lib/runtime/react-observation-coordinator';

export interface AgentToolExecutionLine {
  actionId: string;
  toolName?: string;
  status: 'pending' | 'running' | 'complete' | 'failed' | 'aborted';
  summary?: string;
  error?: string;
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

/**
 * 聊天区过程展示状态只消费 step/tool 安全摘要，不复刻 workbench 执行状态机。
 */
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
      statusLabel: event.event === 'agent.step.completed' && data.stepStatus !== 'CREATED' ? current.statusLabel : '执行中',
      autoExpanded: true,
      steps,
    };
  }

  if (event.event === 'message.delta') {
    const steps = [...current.steps];
    const activeStep = [...steps].reverse().find((step) => step.stepStatus !== 'COMPLETED' && step.stepStatus !== 'FAILED');

    if (!activeStep) {
      return current;
    }

    return {
      ...current,
      steps: steps.map((step) =>
        step.stepIndex === activeStep.stepIndex
          ? { ...step, assistantDecision: `${step.assistantDecision}${event.data.delta ?? ''}` }
          : step,
      ),
    };
  }

  if (event.event === 'tool.call.started' || event.event === 'tool.call.completed') {
    const toolEvent = event as Extract<BoltChatStreamEvent, { event: 'tool.call.started' | 'tool.call.completed' }>;
    const steps = [...current.steps];
    const activeStep = [...steps].reverse().find((step) => step.stepStatus !== 'COMPLETED' && step.stepStatus !== 'FAILED');

    if (!activeStep) {
      return current;
    }

    return {
      ...current,
      steps: steps.map((step) =>
        step.stepIndex === activeStep.stepIndex
          ? {
              ...step,
              tools: upsertTool(step.tools, {
                actionId: toolEvent.data.toolCallId,
                toolName: toolEvent.data.toolName,
                status: toolEvent.event === 'tool.call.started' ? 'running' : 'complete',
              }),
            }
          : step,
      ),
    };
  }

  if (event.event === 'run.completed') {
    return { ...current, statusLabel: '执行完毕' };
  }

  if (event.event === 'run.failed') {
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

/**
 * 把 runtime 执行结果映射到当前活跃 step 的工具行，聊天区只展示安全摘要，不复刻 workbench 细节。
 */
export function applyExecutionEventToAgentRunViewState(
  current: AgentRunViewState,
  event: ReactObservationExecutionEvent,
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
              actionId: event.actionId,
              toolName: event.actionType === 'file' ? 'project_write_file' : 'project_run_command',
              status: mapExecutionStatus(event.status),
              summary: buildExecutionSummary(event),
              error: event.error,
            }),
          }
        : step,
    ),
  };
}

function upsertTool(tools: AgentToolExecutionLine[], tool: AgentToolExecutionLine): AgentToolExecutionLine[] {
  const existing = tools.find((item) => item.actionId === tool.actionId);

  if (!existing) {
    return [...tools, tool];
  }

  return tools.map((item) => (item.actionId === tool.actionId ? { ...item, ...tool } : item));
}

function mapExecutionStatus(
  status: ReactObservationExecutionEvent['status'],
): AgentToolExecutionLine['status'] {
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

function buildExecutionSummary(event: ReactObservationExecutionEvent): string | undefined {
  if (event.actionType === 'file') {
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

function isAgentStepEvent(event: BoltChatStreamEvent): event is BoltChatAgentStepEvent {
  return (
    event.event === 'agent.step.started' ||
    event.event === 'agent.step.waiting_observation' ||
    event.event === 'agent.step.observed' ||
    event.event === 'agent.step.completed'
  );
}
