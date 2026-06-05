import { describe, expect, it } from 'vitest';
import {
  applyExecutionEventToAgentRunViewState,
  createInitialAgentRunViewState,
  reduceAgentRunViewState,
} from '~/lib/runtime/react-step-state';
import type { BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';

describe('react-step-state', () => {
  it('tracks four-state step lifecycle and auto-expands on first step', () => {
    const started = reduceAgentRunViewState(
      createInitialAgentRunViewState(),
      stepEvent('agent.step.started', 'run-1', 1, 'CREATED'),
    );
    const waiting = reduceAgentRunViewState(started, stepEvent('agent.step.waiting_observation', 'run-1', 1, 'WAITING_FOR_OBSERVATION'));
    const completed = reduceAgentRunViewState(waiting, stepEvent('agent.step.completed', 'run-1', 1, 'COMPLETED'));

    expect(started.autoExpanded).toBe(true);
    expect(waiting.steps[0].stepStatus).toBe('WAITING_FOR_OBSERVATION');
    expect(completed.steps[0].stepStatus).toBe('COMPLETED');
  });

  it('maps execution events into active step tool lines', () => {
    const base = reduceAgentRunViewState(
      createInitialAgentRunViewState(),
      stepEvent('agent.step.started', 'run-2', 1, 'CREATED'),
    );
    const next = applyExecutionEventToAgentRunViewState(base, {
      runId: 'run-2',
      artifactId: 'artifact-2',
      actionId: 'action-2',
      actionType: 'shell',
      status: 'failed',
      command: 'npm run build',
      error: 'boom',
      commandPreview: {
        exitCode: 1,
        stderrPreview: 'boom',
        truncated: false,
      },
    });

    expect(next.steps[0].tools[0]).toMatchObject({
      actionId: 'action-2',
      status: 'failed',
      toolName: 'project_run_command',
      error: 'boom',
    });
  });
});

function stepEvent(
  event: BoltChatStreamEvent['event'],
  runId: string,
  stepIndex: number,
  stepStatus: 'CREATED' | 'WAITING_FOR_OBSERVATION' | 'COMPLETED' | 'FAILED',
): Extract<BoltChatStreamEvent, { event: `agent.step.${string}` }> {
  return {
    event: event as Extract<BoltChatStreamEvent, { event: `agent.step.${string}` }>['event'],
    data: {
      protocolVersion: 2,
      runId,
      stepIndex,
      stepStatus,
    },
  };
}
