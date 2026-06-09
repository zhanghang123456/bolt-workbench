import { createScopedLogger } from '~/utils/logger';
import type { ActionStatus } from '~/lib/runtime/action-runner';
import type { BoltChatAgentStepEvent, BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';

const logger = createScopedLogger('reactToolResultCoordinator');

const COMMAND_OUTPUT_PREVIEW_LIMIT = 8 * 1024;
const WORKSPACE_FILE_SAMPLE_LIMIT = 20;

export type ReactToolResultStatus = 'success' | 'error' | 'timeout' | 'cancelled';

export interface ReactToolResultCommandPreview {
  exitCode?: number;
  stdoutPreview?: string;
  stderrPreview?: string;
  truncated: boolean;
}

export interface ReactToolResultExecutionEvent {
  runId: string;
  artifactId: string;
  actionId: string;
  actionType: 'file' | 'shell' | 'start';
  status: ActionStatus;
  filePath?: string;
  command?: string;
  byteLength?: number;
  sha256?: string;
  error?: string;
  commandPreview?: ReactToolResultCommandPreview;
}

export interface ReactToolResultItem {
  toolCallId: string;
  status: ReactToolResultStatus;
  summary: string;
  toolName?: string;
  exitCode?: number;
  stdoutPreview?: string;
  stderrPreview?: string;
  writtenFiles?: string[];
  truncated?: boolean;
  errorCode?: string;
  errorMessage?: string;
}

export interface ReactToolResultRequestBody {
  stepIndex: number;
  submissionId: string;
  toolResults: ReactToolResultItem[];
  workspaceSnapshot: Record<string, unknown>;
  previewState: Record<string, unknown>;
  clientTimestamp: string;
}

export interface ReactToolResultPendingSubmission {
  runId: string;
  body: ReactToolResultRequestBody;
}

interface StepActionSnapshot {
  actionId: string;
  toolName?: string;
}

interface StepTrackingState {
  stepIndex: number;
  submissionId: string;
  stepStatus: 'CREATED' | 'WAITING_FOR_OBSERVATION' | 'COMPLETED' | 'FAILED';
  toolCallCount?: number;
  actionsById: Map<string, StepActionSnapshot>;
  toolResultsSent: boolean;
  terminal: boolean;
}

interface RunTrackingState {
  runId: string;
  previewState: Record<string, unknown>;
  workspaceFiles: string[];
  currentStep?: StepTrackingState;
  pendingSubmission?: ReactToolResultPendingSubmission;
  cancelled: boolean;
  failed: boolean;
  lastSubmittedSubmissionId?: string;
}

export class ReactToolResultCoordinator {
  private readonly runs = new Map<string, RunTrackingState>();

  onChatEvent(event: BoltChatStreamEvent): ReactToolResultPendingSubmission | undefined {
    if (!isAgentStepEvent(event) || !event.data.runId) {
      return undefined;
    }

    const run = this.ensureRun(event.data.runId);

    switch (event.event) {
      case 'agent.step.started': {
        run.currentStep = {
          stepIndex: event.data.stepIndex,
          submissionId: buildSubmissionId(event.data.runId, event.data.stepIndex, []),
          stepStatus: 'CREATED',
          actionsById: new Map(),
          toolResultsSent: false,
          terminal: false,
        };
        run.pendingSubmission = undefined;
        return undefined;
      }
      case 'agent.step.waiting_observation': {
        const step = run.currentStep;

        if (!step || step.stepIndex !== event.data.stepIndex) {
          return undefined;
        }

        step.stepStatus = 'WAITING_FOR_OBSERVATION';
        step.toolCallCount = event.data.toolCallCount;
        return this.tryBuildSubmission(run);
      }
      case 'agent.step.observed':
      case 'agent.step.completed': {
        if (run.currentStep && run.currentStep.stepIndex === event.data.stepIndex) {
          run.currentStep.stepStatus = event.data.stepStatus;
          run.currentStep.terminal = true;
        }

        return undefined;
      }
      default:
        return undefined;
    }
  }

  onProjectAction(runId: string, actionId: string, toolName?: string): void {
    const run = this.runs.get(runId);
    const step = run?.currentStep;

    if (!step) {
      return;
    }

    step.actionsById.set(actionId, { actionId, toolName });
  }

  onExecutionEvent(event: ReactToolResultExecutionEvent): ReactToolResultPendingSubmission | undefined {
    const run = this.runs.get(event.runId);

    if (!run?.currentStep || run.cancelled || run.failed) {
      return undefined;
    }

    const step = run.currentStep;

    if (!step.actionsById.has(event.actionId)) {
      step.actionsById.set(event.actionId, {
        actionId: event.actionId,
        toolName: event.actionType === 'shell' || event.actionType === 'start' ? 'project_run_command' : 'project_write_file',
      });
    }

    return this.tryBuildSubmission(run);
  }

  markRunFailed(runId: string): void {
    const run = this.ensureRun(runId);
    run.failed = true;
    run.pendingSubmission = undefined;

    if (run.currentStep) {
      run.currentStep.terminal = true;
    }
  }

  markRunCancelled(runId: string): void {
    const run = this.ensureRun(runId);
    run.cancelled = true;
    run.pendingSubmission = undefined;

    if (run.currentStep) {
      run.currentStep.terminal = true;
    }
  }

  updateRuntimeSnapshot(runId: string, snapshot: { workspaceFiles?: string[]; previewState?: Record<string, unknown> }): void {
    const run = this.ensureRun(runId);

    if (snapshot.workspaceFiles) {
      run.workspaceFiles = snapshot.workspaceFiles.slice(0, WORKSPACE_FILE_SAMPLE_LIMIT);
    }

    if (snapshot.previewState) {
      run.previewState = snapshot.previewState;
    }
  }

  markSubmissionCompleted(runId: string, submissionId: string): void {
    const run = this.runs.get(runId);
    const step = run?.currentStep;

    if (!run || !step || step.submissionId !== submissionId) {
      return;
    }

    step.toolResultsSent = true;
    run.lastSubmittedSubmissionId = submissionId;
    run.pendingSubmission = undefined;
  }

  resetRun(runId?: string): void {
    if (!runId) {
      this.runs.clear();
      return;
    }

    this.runs.delete(runId);
  }

  private ensureRun(runId: string): RunTrackingState {
    const existing = this.runs.get(runId);

    if (existing) {
      return existing;
    }

    const created: RunTrackingState = {
      runId,
      previewState: {},
      workspaceFiles: [],
      cancelled: false,
      failed: false,
    };
    this.runs.set(runId, created);
    return created;
  }

  private tryBuildSubmission(run: RunTrackingState): ReactToolResultPendingSubmission | undefined {
    const step = run.currentStep;

    if (!step || step.stepStatus !== 'WAITING_FOR_OBSERVATION' || step.toolResultsSent || step.terminal) {
      return undefined;
    }

    if (run.cancelled || run.failed) {
      return undefined;
    }

    if (run.lastSubmittedSubmissionId === step.submissionId) {
      return undefined;
    }

    const executionEvents = getExecutionEventsForRun(run.runId);
    const trackedEvents = executionEvents.filter((item) => step.actionsById.has(item.actionId));

    if (trackedEvents.length === 0) {
      return undefined;
    }

    const pendingEvents = trackedEvents.filter((item) => item.status === 'pending' || item.status === 'running');

    if (pendingEvents.length > 0) {
      return undefined;
    }

    const submissionId = buildSubmissionId(run.runId, step.stepIndex, trackedEvents.map((item) => item.actionId));
    step.submissionId = submissionId;
    const toolResults = trackedEvents.map((item) => toToolResult(item, step.actionsById.get(item.actionId)?.toolName));
    const submission: ReactToolResultPendingSubmission = {
      runId: run.runId,
      body: {
        stepIndex: step.stepIndex,
        submissionId,
        toolResults,
        workspaceSnapshot: {
          fileCount: run.workspaceFiles.length,
          files: run.workspaceFiles,
        },
        previewState: run.previewState,
        clientTimestamp: new Date().toISOString(),
      },
    };

    run.pendingSubmission = submission;
    return submission;
  }
}

const executionEventsByRun = new Map<string, Map<string, ReactToolResultExecutionEvent>>();

export function recordToolResultExecutionEvent(event: ReactToolResultExecutionEvent): void {
  const runMap = executionEventsByRun.get(event.runId) ?? new Map<string, ReactToolResultExecutionEvent>();
  runMap.set(event.actionId, event);
  executionEventsByRun.set(event.runId, runMap);
}

export function clearToolResultExecutionEvents(runId: string): void {
  executionEventsByRun.delete(runId);
}

function getExecutionEventsForRun(runId: string): ReactToolResultExecutionEvent[] {
  return Array.from(executionEventsByRun.get(runId)?.values() ?? []);
}

function toToolResult(
  event: ReactToolResultExecutionEvent,
  toolName?: string,
): ReactToolResultItem {
  const status = mapActionStatus(event.status);
  const summary =
    event.actionType === 'file'
      ? buildFileSummary(event, status)
      : buildCommandSummary(event, status);

  return {
    toolCallId: event.actionId,
    status,
    summary,
    toolName,
    exitCode: event.commandPreview?.exitCode,
    stdoutPreview: event.commandPreview?.stdoutPreview,
    stderrPreview: event.commandPreview?.stderrPreview,
    writtenFiles: event.filePath ? [event.filePath] : undefined,
    truncated: event.commandPreview?.truncated ?? false,
    errorCode: status === 'error' ? 'runtime_error' : status === 'cancelled' ? 'user_cancelled' : undefined,
    errorMessage: status === 'error' || status === 'cancelled' ? event.error : undefined,
  };
}

function mapActionStatus(status: ActionStatus): ReactToolResultStatus {
  switch (status) {
    case 'complete':
      return 'success';
    case 'aborted':
      return 'cancelled';
    case 'failed':
      return 'error';
    default:
      return 'timeout';
  }
}

function buildFileSummary(event: ReactToolResultExecutionEvent, status: ReactToolResultStatus): string {
  if (status === 'success') {
    return `Wrote ${event.filePath ?? event.actionId}${typeof event.byteLength === 'number' ? ` (${event.byteLength} bytes)` : ''}`;
  }

  if (status === 'cancelled') {
    return `Cancelled file write ${event.filePath ?? event.actionId}`;
  }

  return `Failed file write ${event.filePath ?? event.actionId}`;
}

function buildCommandSummary(event: ReactToolResultExecutionEvent, status: ReactToolResultStatus): string {
  if (status === 'success') {
    return `Executed command: ${event.command ?? event.actionId}`;
  }

  if (status === 'cancelled') {
    return `Cancelled command: ${event.command ?? event.actionId}`;
  }

  return `Command failed: ${event.command ?? event.actionId}`;
}

function buildSubmissionId(runId: string, stepIndex: number, toolCallIds: string[]): string {
  const suffix = toolCallIds.length > 0 ? toolCallIds.join('_') : 'none';
  return `${runId}-step-${stepIndex}-tools-${suffix}`;
}

function isAgentStepEvent(event: BoltChatStreamEvent): event is BoltChatAgentStepEvent {
  return (
    event.event === 'agent.step.started' ||
    event.event === 'agent.step.waiting_observation' ||
    event.event === 'agent.step.observed' ||
    event.event === 'agent.step.completed'
  );
}

export function truncateCommandOutput(output: string | undefined): ReactToolResultCommandPreview {
  const safeOutput = output ?? '';

  if (safeOutput.length <= COMMAND_OUTPUT_PREVIEW_LIMIT) {
    return {
      stdoutPreview: safeOutput || undefined,
      truncated: false,
    };
  }

  logger.debug('command output truncated for tool result preview', { originalLength: safeOutput.length });

  return {
    stdoutPreview: safeOutput.slice(0, COMMAND_OUTPUT_PREVIEW_LIMIT),
    truncated: true,
  };
}
