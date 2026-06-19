import { describe, expect, it } from 'vitest';
import {
  applyExecutionEventToAgentRunViewState,
  applyToolErrorToAgentRunViewState,
  applyToolProgressToAgentRunViewState,
  applyToolResultToAgentRunViewState,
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
    const waiting = reduceAgentRunViewState(started, stepEvent('agent.step.waiting_tool_results', 'run-1', 1, 'WAITING_FOR_OBSERVATION'));
    const completed = reduceAgentRunViewState(waiting, stepEvent('agent.step.completed', 'run-1', 1, 'COMPLETED'));

    expect(started.autoExpanded).toBe(true);
    expect(waiting.steps[0].stepStatus).toBe('WAITING_FOR_OBSERVATION');
    expect(completed.steps[0].stepStatus).toBe('COMPLETED');
  });

  it('maps tool execution events into active step tool lines', () => {
    const base = reduceAgentRunViewState(
      createInitialAgentRunViewState(),
      stepEvent('agent.step.started', 'run-2', 1, 'CREATED'),
    );
    const next = applyExecutionEventToAgentRunViewState(base, {
      runId: 'run-2',
      stepIndex: 1,
      commandId: 'command-2',
      toolCallId: 'tool-call-2',
      toolName: 'project_run_command',
      status: 'failed',
      command: 'npm run build',
      error: 'boom',
      commandPreview: {
        exitCode: 1,
        stderrTail: 'boom',
        truncated: false,
      },
    });

    expect(next.steps[0].tools[0]).toMatchObject({
      commandId: 'command-2',
      toolCallId: 'tool-call-2',
      toolName: 'project_run_command',
      status: 'failed',
      error: 'boom',
    });
  });

  it('applies tool progress, result, and error using commandId', () => {
    const base = reduceAgentRunViewState(
      createInitialAgentRunViewState(),
      stepEvent('agent.step.waiting_tool_results', 'run-3', 2, 'WAITING_FOR_OBSERVATION'),
    );

    const withProgress = applyToolProgressToAgentRunViewState(base, {
      jsonrpc: '2.0',
      method: 'tool/progress',
      params: {
        commandId: 'command-3',
        runId: 'run-3',
        stepIndex: 2,
        toolCallId: 'tool-call-3',
        toolName: 'project_run_command',
        stream: 'stdout',
        sequence: 1,
        delta: 'vite building...\n',
      },
    });

    const withResult = applyToolResultToAgentRunViewState(withProgress, {
      jsonrpc: '2.0',
      id: 'command-3',
      result: {
        commandId: 'command-3',
        runId: 'run-3',
        stepIndex: 2,
        toolCallId: 'tool-call-3',
        toolName: 'project_run_command',
        status: 'success',
        summary: 'Command exited with code 0',
      },
    });

    const withError = applyToolErrorToAgentRunViewState(withResult, {
      jsonrpc: '2.0',
      id: 'command-4',
      error: {
        code: -32010,
        message: 'Command exited with non-zero code',
        data: {
          commandId: 'command-4',
          runId: 'run-3',
          stepIndex: 2,
          toolCallId: 'tool-call-4',
          toolName: 'project_run_command',
          errorCode: 'COMMAND_EXIT_NONZERO',
          summary: 'Build failed',
        },
      },
    });

    expect(withProgress.steps[0].tools[0]).toMatchObject({
      commandId: 'command-3',
      status: 'running',
      progress: 'vite building...\n',
    });
    expect(withResult.steps[0].tools[0]).toMatchObject({
      commandId: 'command-3',
      status: 'complete',
      summary: 'Command exited with code 0',
    });
    expect(withError.steps[0].tools[1]).toMatchObject({
      commandId: 'command-4',
      status: 'failed',
      error: 'COMMAND_EXIT_NONZERO',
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
