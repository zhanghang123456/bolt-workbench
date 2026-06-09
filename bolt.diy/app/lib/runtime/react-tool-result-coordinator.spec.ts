import { describe, expect, it } from 'vitest';
import {
  clearToolResultExecutionEvents,
  ReactToolResultCoordinator,
  recordToolResultExecutionEvent,
  truncateCommandOutput,
  type ReactToolResultExecutionEvent,
} from '~/lib/runtime/react-tool-result-coordinator';
import type { BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';

describe('ReactToolResultCoordinator', () => {
  it('submits once after all tracked actions complete', () => {
    const coordinator = new ReactToolResultCoordinator();
    const runId = 'run-1';

    coordinator.onChatEvent(stepEvent('agent.step.started', runId, 1, 'CREATED'));
    coordinator.onProjectAction(runId, 'action-file', 'project_write_file');
    coordinator.onProjectAction(runId, 'action-shell', 'project_run_command');

    recordToolResultExecutionEvent(fileEvent(runId, 'action-file', 'complete'));
    expect(coordinator.onExecutionEvent(fileEvent(runId, 'action-file', 'complete'))).toBeUndefined();

    coordinator.onChatEvent(stepEvent('agent.step.waiting_observation', runId, 1, 'WAITING_FOR_OBSERVATION', 2));
    recordToolResultExecutionEvent(shellEvent(runId, 'action-shell', 'complete'));
    const submission = coordinator.onExecutionEvent(shellEvent(runId, 'action-shell', 'complete'));

    expect(submission).toBeTruthy();
    expect(submission?.body.toolResults).toHaveLength(2);
    expect(submission?.body.toolResults.map((item) => item.toolCallId)).toEqual(['action-file', 'action-shell']);

    coordinator.markSubmissionCompleted(runId, submission!.body.submissionId);
    expect(coordinator.onExecutionEvent(shellEvent(runId, 'action-shell', 'complete'))).toBeUndefined();

    clearToolResultExecutionEvents(runId);
  });

  it('does not emit after run cancellation', () => {
    const coordinator = new ReactToolResultCoordinator();
    const runId = 'run-cancel';

    coordinator.onChatEvent(stepEvent('agent.step.started', runId, 1, 'CREATED'));
    coordinator.onProjectAction(runId, 'action-file', 'project_write_file');
    coordinator.onChatEvent(stepEvent('agent.step.waiting_observation', runId, 1, 'WAITING_FOR_OBSERVATION', 1));
    coordinator.markRunCancelled(runId);
    recordToolResultExecutionEvent(fileEvent(runId, 'action-file', 'complete'));

    expect(coordinator.onExecutionEvent(fileEvent(runId, 'action-file', 'complete'))).toBeUndefined();
    clearToolResultExecutionEvents(runId);
  });

  it('truncates long command output and marks truncated', () => {
    const preview = truncateCommandOutput('x'.repeat(9000));

    expect(preview.truncated).toBe(true);
    expect(preview.stdoutPreview?.length).toBe(8192);
  });
});

function stepEvent(
  event: BoltChatStreamEvent['event'],
  runId: string,
  stepIndex: number,
  stepStatus: 'CREATED' | 'WAITING_FOR_OBSERVATION' | 'COMPLETED' | 'FAILED',
  toolCallCount?: number,
): Extract<BoltChatStreamEvent, { event: `agent.step.${string}` }> {
  return {
    event: event as Extract<BoltChatStreamEvent, { event: `agent.step.${string}` }>['event'],
    data: {
      protocolVersion: 2,
      runId,
      stepIndex,
      stepStatus,
      toolCallCount,
    },
  };
}

function fileEvent(
  runId: string,
  actionId: string,
  status: ReactToolResultExecutionEvent['status'],
): ReactToolResultExecutionEvent {
  return {
    runId,
    artifactId: 'artifact-1',
    actionId,
    actionType: 'file',
    status,
    filePath: 'src/App.tsx',
    byteLength: 128,
  };
}

function shellEvent(
  runId: string,
  actionId: string,
  status: ReactToolResultExecutionEvent['status'],
): ReactToolResultExecutionEvent {
  return {
    runId,
    artifactId: 'artifact-1',
    actionId,
    actionType: 'shell',
    status,
    command: 'npm run build',
    commandPreview: {
      exitCode: 0,
      stdoutPreview: 'build ok',
      truncated: false,
    },
  };
}
