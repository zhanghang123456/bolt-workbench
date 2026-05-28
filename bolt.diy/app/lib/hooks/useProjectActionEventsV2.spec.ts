// @vitest-environment jsdom
import { renderHook, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';
import { ProjectActionV2Aggregator } from '~/lib/runtime/project-action-event-v2';

const effectMocks = vi.hoisted(() => ({
  applyProjectActionEffect: vi.fn(),
  failProjectActionsForRun: vi.fn(),
  resetStructuredActionRegistry: vi.fn(),
}));

vi.mock('~/lib/hooks/project-action-effects', () => ({
  applyProjectActionEffect: effectMocks.applyProjectActionEffect,
  failProjectActionsForRun: effectMocks.failProjectActionsForRun,
}));

vi.mock('~/lib/runtime/project-action-execution-registry', () => ({
  resetStructuredActionRegistry: effectMocks.resetStructuredActionRegistry,
}));

import { useProjectActionEventsV2 } from './useProjectActionEventsV2';

describe('useProjectActionEventsV2', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('普通 native project.action artifact.opened 会触发聊天区占位回调并保持去重', async () => {
    const onArtifactOpened = vi.fn();
    const events: BoltChatStreamEvent[] = [
      {
        event: 'project.action.artifact.opened',
        data: {
          protocolVersion: 2,
          runId: 'run-1',
          artifactId: 'artifact-1',
          actionId: 'artifact-open',
          sequence: 1,
          title: 'Create project files',
        },
      },
    ];

    const { rerender } = renderHook(({ streamEvents }) => useProjectActionEventsV2(streamEvents, { onArtifactOpened }), {
      initialProps: { streamEvents: events },
    });

    await waitFor(() =>
      expect(onArtifactOpened).toHaveBeenCalledWith({
        kind: 'artifactOpen',
        runId: 'run-1',
        artifactId: 'artifact-1',
        title: 'Create project files',
      }),
    );
    expect(effectMocks.applyProjectActionEffect).toHaveBeenCalledTimes(1);

    rerender({ streamEvents: [...events] });

    expect(onArtifactOpened).toHaveBeenCalledTimes(1);
    expect(effectMocks.applyProjectActionEffect).toHaveBeenCalledTimes(1);
  });

  it('只把新增事件交给 aggregator，避免重复扫描已处理 events', async () => {
    const consumeSpy = vi.spyOn(ProjectActionV2Aggregator.prototype, 'consume');
    const firstEvent = projectActionEvent('project.action.artifact.opened', {
      actionId: 'artifact-open',
      sequence: 1,
      title: 'Create project files',
    });
    const secondEvent = projectActionEvent('project.action.file.opened', {
      actionId: 'file-open',
      sequence: 2,
      path: 'src/App.tsx',
    });

    const { rerender } = renderHook(({ streamEvents }) => useProjectActionEventsV2(streamEvents), {
      initialProps: { streamEvents: [firstEvent] },
    });

    await waitFor(() => expect(effectMocks.applyProjectActionEffect).toHaveBeenCalledTimes(1));
    expect(consumeSpy).toHaveBeenCalledTimes(1);

    rerender({ streamEvents: [firstEvent, secondEvent] });

    await waitFor(() => expect(effectMocks.applyProjectActionEffect).toHaveBeenCalledTimes(2));
    expect(consumeSpy).toHaveBeenCalledTimes(2);
    expect(effectMocks.applyProjectActionEffect).toHaveBeenLastCalledWith(
      expect.objectContaining({ kind: 'fileOpen', actionId: 'file-open' }),
    );

    consumeSpy.mockRestore();
  });

  it('事件列表清空后重置 processed index 与聚合状态', async () => {
    const event = projectActionEvent('project.action.artifact.opened', {
      actionId: 'artifact-open',
      sequence: 1,
      title: 'Create project files',
    });

    const { rerender } = renderHook(({ streamEvents }) => useProjectActionEventsV2(streamEvents), {
      initialProps: { streamEvents: [event] },
    });

    await waitFor(() => expect(effectMocks.applyProjectActionEffect).toHaveBeenCalledTimes(1));

    rerender({ streamEvents: [] });
    await waitFor(() => expect(effectMocks.resetStructuredActionRegistry).toHaveBeenCalledTimes(1));

    rerender({ streamEvents: [event] });

    await waitFor(() => expect(effectMocks.applyProjectActionEffect).toHaveBeenCalledTimes(2));
  });

  it('run.failed 只对新增失败事件触发一次终态收口', async () => {
    const failedEvent: BoltChatStreamEvent = {
      event: 'run.failed',
      data: {
        protocolVersion: 2,
        runId: 'run-1',
        code: 'PROVIDER_ERROR',
        message: 'Provider stream failed',
      },
    };

    const { rerender } = renderHook(({ streamEvents }) => useProjectActionEventsV2(streamEvents), {
      initialProps: { streamEvents: [failedEvent] },
    });

    await waitFor(() =>
      expect(effectMocks.failProjectActionsForRun).toHaveBeenCalledWith('run-1', 'Provider stream failed'),
    );

    rerender({ streamEvents: [failedEvent] });

    expect(effectMocks.failProjectActionsForRun).toHaveBeenCalledTimes(1);
  });

  it('事件列表清空时重置聚合器与结构化执行 registry', async () => {
    renderHook(() => useProjectActionEventsV2([]));

    await waitFor(() => expect(effectMocks.resetStructuredActionRegistry).toHaveBeenCalledTimes(1));
  });
});

function projectActionEvent(event: BoltChatStreamEvent['event'], data: Record<string, unknown>): BoltChatStreamEvent {
  return {
    event,
    data: {
      protocolVersion: 2,
      runId: 'run-1',
      artifactId: 'artifact-1',
      ...data,
    },
  } as BoltChatStreamEvent;
}
