import { createScopedLogger } from '~/utils/logger';
import type { ActionStatus } from '~/lib/runtime/action-runner';
import type { BoltChatAgentStepEvent, BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';

const logger = createScopedLogger('reactObservationCoordinator');

const COMMAND_OUTPUT_PREVIEW_LIMIT = 8 * 1024;
const WORKSPACE_FILE_SAMPLE_LIMIT = 20;

export type ReactObservationActionStatus = 'success' | 'error' | 'timeout' | 'cancelled';

export interface ReactObservationCommandPreview {
  exitCode?: number;
  stdoutPreview?: string;
  stderrPreview?: string;
  truncated: boolean;
}

export interface ReactObservationExecutionEvent {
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
  commandPreview?: ReactObservationCommandPreview;
}

export interface ReactObservationRequestResult {
  actionId: string;
  status: ReactObservationActionStatus;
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

export interface ReactObservationRequestBody {
  stepIndex: number;
  batchId: string;
  results: ReactObservationRequestResult[];
  workspaceSummary: Record<string, unknown>;
  previewState: Record<string, unknown>;
  clientTimestamp: string;
}

export interface ReactObservationPendingSubmission {
  runId: string;
  body: ReactObservationRequestBody;
}

interface StepActionSnapshot {
  actionId: string;
  toolName?: string;
}

interface StepTrackingState {
  stepIndex: number;
  batchId: string;
  stepStatus: 'CREATED' | 'WAITING_FOR_OBSERVATION' | 'COMPLETED' | 'FAILED';
  toolCallCount?: number;
  actionsById: Map<string, StepActionSnapshot>;
  observationSent: boolean;
  terminal: boolean;
}

interface RunTrackingState {
  runId: string;
  previewState: Record<string, unknown>;
  workspaceFiles: string[];
  currentStep?: StepTrackingState;
  pendingSubmission?: ReactObservationPendingSubmission;
  cancelled: boolean;
  failed: boolean;
  lastSubmittedBatchId?: string;
}

/**
 * observation 协调器贴近 runtime/workbench 维护 run/step/batch 聚合，不把执行事实散落到聊天 UI。
 */
export class ReactObservationCoordinator {
  private readonly runs = new Map<string, RunTrackingState>();

  /**
   * 处理 typed SSE v2 中的 step 事件，只记录当前 run 等待中的 observation 事实。
   */
  onChatEvent(event: BoltChatStreamEvent): ReactObservationPendingSubmission | undefined {
    if (!isAgentStepEvent(event) || !event.data.runId) {
      return undefined;
    }

    const run = this.ensureRun(event.data.runId);

    switch (event.event) {
      case 'agent.step.started': {
        run.currentStep = {
          stepIndex: event.data.stepIndex,
          batchId: buildBatchId(event.data.runId, event.data.stepIndex),
          stepStatus: 'CREATED',
          actionsById: new Map(),
          observationSent: false,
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

  /**
   * 记录 project.action 已进入当前 step，用于 observation results 按 actionId 对齐。
   */
  onProjectAction(runId: string, actionId: string, toolName?: string): void {
    const run = this.runs.get(runId);
    const step = run?.currentStep;

    if (!step) {
      return;
    }

    step.actionsById.set(actionId, { actionId, toolName });
  }

  /**
   * workbench/action runner 每次动作状态变化都会进来，等待中的 step 会据此判断是否可上报。
   */
  onExecutionEvent(event: ReactObservationExecutionEvent): ReactObservationPendingSubmission | undefined {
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

  /**
   * 当前 run 失败后停止 observation 继续上报，避免终态之后再提交脏批次。
   */
  markRunFailed(runId: string): void {
    const run = this.ensureRun(runId);
    run.failed = true;
    run.pendingSubmission = undefined;

    if (run.currentStep) {
      run.currentStep.terminal = true;
    }
  }

  /**
   * 当前 run 被用户取消后停止 observation，防止页面仍有延迟动作回传。
   */
  markRunCancelled(runId: string): void {
    const run = this.ensureRun(runId);
    run.cancelled = true;
    run.pendingSubmission = undefined;

    if (run.currentStep) {
      run.currentStep.terminal = true;
    }
  }

  /**
   * 更新工作区与预览摘要，避免 observation POST 再去 UI 层倒推这些事实。
   */
  updateRuntimeSnapshot(runId: string, snapshot: { workspaceFiles?: string[]; previewState?: Record<string, unknown> }): void {
    const run = this.ensureRun(runId);

    if (snapshot.workspaceFiles) {
      run.workspaceFiles = snapshot.workspaceFiles.slice(0, WORKSPACE_FILE_SAMPLE_LIMIT);
    }

    if (snapshot.previewState) {
      run.previewState = snapshot.previewState;
    }
  }

  /**
   * 提交成功后标记批次已发送，保证重复执行事件不会再二次上报同一 batch。
   */
  markSubmissionCompleted(runId: string, batchId: string): void {
    const run = this.runs.get(runId);
    const step = run?.currentStep;

    if (!run || !step || step.batchId !== batchId) {
      return;
    }

    step.observationSent = true;
    run.lastSubmittedBatchId = batchId;
    run.pendingSubmission = undefined;
  }

  /**
   * 新一轮 stream 开始或 events 重置时显式清理，避免跨 run 污染。
   */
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

  private tryBuildSubmission(run: RunTrackingState): ReactObservationPendingSubmission | undefined {
    const step = run.currentStep;

    if (!step || step.stepStatus !== 'WAITING_FOR_OBSERVATION' || step.observationSent || step.terminal) {
      return undefined;
    }

    if (run.cancelled || run.failed) {
      return undefined;
    }

    if (run.lastSubmittedBatchId === step.batchId) {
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

    const results = trackedEvents.map((item) => toObservationResult(item, step.actionsById.get(item.actionId)?.toolName));
    const submission: ReactObservationPendingSubmission = {
      runId: run.runId,
      body: {
        stepIndex: step.stepIndex,
        batchId: step.batchId,
        results,
        workspaceSummary: {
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

const executionEventsByRun = new Map<string, Map<string, ReactObservationExecutionEvent>>();

/**
 * 记录 runtime 执行结果快照，供 observation coordinator 以只读方式做批次判定。
 */
export function recordObservationExecutionEvent(event: ReactObservationExecutionEvent): void {
  const runMap = executionEventsByRun.get(event.runId) ?? new Map<string, ReactObservationExecutionEvent>();
  runMap.set(event.actionId, event);
  executionEventsByRun.set(event.runId, runMap);
}

/**
 * run 终态后清理执行快照，避免旧动作污染下一轮 observation 聚合。
 */
export function clearObservationExecutionEvents(runId: string): void {
  executionEventsByRun.delete(runId);
}

function getExecutionEventsForRun(runId: string): ReactObservationExecutionEvent[] {
  return Array.from(executionEventsByRun.get(runId)?.values() ?? []);
}

function toObservationResult(
  event: ReactObservationExecutionEvent,
  toolName?: string,
): ReactObservationRequestResult {
  const status = mapActionStatus(event.status);
  const summary =
    event.actionType === 'file'
      ? buildFileSummary(event, status)
      : buildCommandSummary(event, status);

  return {
    actionId: event.actionId,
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

function mapActionStatus(status: ActionStatus): ReactObservationActionStatus {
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

function buildFileSummary(event: ReactObservationExecutionEvent, status: ReactObservationActionStatus): string {
  if (status === 'success') {
    return `Wrote ${event.filePath ?? event.actionId}${typeof event.byteLength === 'number' ? ` (${event.byteLength} bytes)` : ''}`;
  }

  if (status === 'cancelled') {
    return `Cancelled file write ${event.filePath ?? event.actionId}`;
  }

  return `Failed file write ${event.filePath ?? event.actionId}`;
}

function buildCommandSummary(event: ReactObservationExecutionEvent, status: ReactObservationActionStatus): string {
  if (status === 'success') {
    return `Executed command: ${event.command ?? event.actionId}`;
  }

  if (status === 'cancelled') {
    return `Cancelled command: ${event.command ?? event.actionId}`;
  }

  return `Command failed: ${event.command ?? event.actionId}`;
}

function buildBatchId(runId: string, stepIndex: number): string {
  return `${runId}-step-${stepIndex}`;
}

function isAgentStepEvent(event: BoltChatStreamEvent): event is BoltChatAgentStepEvent {
  return (
    event.event === 'agent.step.started' ||
    event.event === 'agent.step.waiting_observation' ||
    event.event === 'agent.step.observed' ||
    event.event === 'agent.step.completed'
  );
}

export function truncateCommandOutput(output: string | undefined): ReactObservationCommandPreview {
  const safeOutput = output ?? '';

  if (safeOutput.length <= COMMAND_OUTPUT_PREVIEW_LIMIT) {
    return {
      stdoutPreview: safeOutput || undefined,
      truncated: false,
    };
  }

  logger.debug('command output truncated for observation preview', { originalLength: safeOutput.length });

  return {
    stdoutPreview: safeOutput.slice(0, COMMAND_OUTPUT_PREVIEW_LIMIT),
    truncated: true,
  };
}
