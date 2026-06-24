// @vitest-environment jsdom
import { act, renderHook, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  BoltChatSseParser,
  parseBoltChatJsonl,
  parseBoltChatSseText,
  reduceBoltChatStreamEvents,
  toSseText,
} from '~/lib/runtime/bolt-chat-stream';
import { useBoltChatStream } from '~/lib/hooks/useBoltChatStream';

afterEach(() => {
  vi.restoreAllMocks();
});

function fixture(path: string): string {
  return readFixture(path);
}

describe('BoltChatSseParser', () => {
  it('handles standard SSE frames split across chunks', () => {
    const sse = toSseText([
      { event: 'run.started', data: { protocolVersion: 2, runId: 'run-1', assistantMessageId: 'm-1' } },
      { event: 'message.delta', data: { protocolVersion: 2, runId: 'run-1', messageId: 'm-1', delta: 'Hel' } },
      { event: 'message.delta', data: { protocolVersion: 2, runId: 'run-1', messageId: 'm-1', delta: 'lo' } },
      { event: 'run.completed', data: { protocolVersion: 2, runId: 'run-1', finishReason: 'stop' } },
    ]);
    const parser = new BoltChatSseParser();
    const events = [
      ...parser.push(sse.slice(0, 13)),
      ...parser.push(sse.slice(13, 64)),
      ...parser.push(sse.slice(64)),
      ...parser.flush(),
    ];

    expect(events.map((event) => event.event)).toEqual([
      'run.started',
      'message.delta',
      'message.delta',
      'run.completed',
    ]);

    const state = reduceBoltChatStreamEvents(events);
    expect(state.isLoading).toBe(false);
    expect(state.messages[0]).toMatchObject({ id: 'm-1', content: 'Hello' });
  });

  it('can consume C-V2 smoke JSONL fixture through SSE framing', () => {
    const fixtureEvents = parseBoltChatJsonl(fixture('smoke.jsonl'));
    const events = parseBoltChatSseText(toSseText(fixtureEvents));
    const state = reduceBoltChatStreamEvents(events);

    expect(events.map((event) => event.event)).toEqual([
      'run.started',
      'message.delta',
      'message.completed',
      'run.completed',
    ]);
    expect(state.messages[0]).toMatchObject({ id: 'message-assistant-smoke', content: 'Hello', completed: true });
    expect(state.isLoading).toBe(false);
  });

  it('keeps generated content when run.failed arrives', () => {
    const events = parseBoltChatSseText(
      toSseText([
        { event: 'run.started', data: { protocolVersion: 2, runId: 'run-error', assistantMessageId: 'm-error' } },
        { event: 'message.delta', data: { protocolVersion: 2, runId: 'run-error', messageId: 'm-error', delta: 'partial' } },
        {
          event: 'run.failed',
          data: {
            protocolVersion: 2,
            runId: 'run-error',
            code: 'PROVIDER_ERROR',
            message: 'Provider stream failed',
            recoverable: false,
          },
        },
      ]),
    );
    const state = reduceBoltChatStreamEvents(events);

    expect(state.messages[0]?.content).toBe('partial');
    expect(state.error).toMatchObject({ code: 'PROVIDER_ERROR', message: 'Provider stream failed' });
    expect(state.isLoading).toBe(false);
  });

  it('can consume C-V2 provider-error fixture without leaking provider secrets', () => {
    const events = parseBoltChatSseText(toSseText(parseBoltChatJsonl(fixture('provider-error.jsonl'))));
    const state = reduceBoltChatStreamEvents(events);

    expect(events.map((event) => event.event)).toEqual(['run.started', 'run.failed']);
    expect(state.error).toMatchObject({ code: 'PROVIDER_ERROR', message: 'Provider stream failed' });
    expect(JSON.stringify(events)).not.toContain('sk-');
    expect(JSON.stringify(events)).not.toContain('apiKey');
    expect(state.isLoading).toBe(false);
  });

  it('stops client-side streaming by aborting fetch and releasing the reader lock', async () => {
    const releaseLock = vi.fn();
    let capturedSignal: AbortSignal | undefined;
    let rejectRead: ((reason?: unknown) => void) | undefined;
    const read = vi.fn(
      () =>
        new Promise<ReadableStreamReadResult<Uint8Array>>((_, reject) => {
          rejectRead = reject;
        }),
    );
    const fetchMock = vi.fn(async (_url: string, init?: RequestInit) => {
      capturedSignal = init?.signal ?? undefined;
      return {
        ok: true,
        status: 200,
        body: {
          getReader: () => ({ read, releaseLock }),
        },
      } as unknown as Response;
    });
    vi.stubGlobal('fetch', fetchMock);

    const { result } = renderHook(() => useBoltChatStream({ api: '/api/chat' }));
    let streamPromise: Promise<void> | undefined;
    await act(async () => {
      streamPromise = result.current.start({ body: { messages: [] } });
    });

    await waitFor(() => expect(read).toHaveBeenCalled());
    await act(async () => {
      result.current.stop();
    });
    rejectRead?.(new DOMException('The operation was aborted.', 'AbortError'));
    await streamPromise;

    expect(fetchMock).toHaveBeenCalledWith('/api/chat', expect.objectContaining({ method: 'POST' }));
    expect(capturedSignal?.aborted).toBe(true);
    expect(releaseLock).toHaveBeenCalledTimes(1);
    expect(result.current.isLoading).toBe(false);
  });

  it('does not retain tool.call.delta in long-lived events state', async () => {
    const read = vi
      .fn()
      .mockResolvedValueOnce({
        done: false,
        value: new TextEncoder().encode(
          toSseText([
            { event: 'run.started', data: { protocolVersion: 2, runId: 'run-tool', assistantMessageId: 'm-tool' } },
            {
              event: 'tool.call.started',
              data: { protocolVersion: 2, runId: 'run-tool', toolCallId: 'tool-1', toolName: 'write_file', status: 'started' },
            },
            {
              event: 'tool.call.delta',
              data: { protocolVersion: 2, runId: 'run-tool', toolCallId: 'tool-1', toolName: 'write_file', status: 'delta' },
            },
            {
              event: 'tool.call.completed',
              data: { protocolVersion: 2, runId: 'run-tool', toolCallId: 'tool-1', toolName: 'write_file', status: 'completed' },
            },
            { event: 'run.completed', data: { protocolVersion: 2, runId: 'run-tool', finishReason: 'tool_calls' } },
          ]),
        ),
      })
      .mockResolvedValueOnce({ done: true });
    const releaseLock = vi.fn();
    const onEvent = vi.fn();
    vi.stubGlobal(
      'fetch',
      vi.fn(async () => ({
        ok: true,
        status: 200,
        body: {
          getReader: () => ({ read, releaseLock }),
        },
      })),
    );

    const { result } = renderHook(() => useBoltChatStream({ api: '/api/chat', onEvent }));
    await act(async () => {
      await result.current.start({ body: { messages: [] } });
    });

    expect(result.current.events.map((event) => event.event)).toEqual([
      'run.started',
      'tool.call.started',
      'tool.call.completed',
      'run.completed',
    ]);
    expect(onEvent.mock.calls.map(([event]) => event.event)).toContain('tool.call.delta');
    expect(result.current.isLoading).toBe(false);
  });

  it('treats legacy unknown events as display-only leftovers', () => {
    const events = parseBoltChatSseText(
      toSseText([
        { event: 'run.started', data: { protocolVersion: 2, runId: 'run-legacy', assistantMessageId: 'm-legacy' } },
        {
          event: 'legacy.file.delta',
          data: { protocolVersion: 2, runId: 'run-legacy', artifactId: 'artifact-1', actionId: 'action-1', sequence: 1 },
        },
        { event: 'message.delta', data: { protocolVersion: 2, runId: 'run-legacy', messageId: 'm-legacy', delta: 'ok' } },
        { event: 'run.completed', data: { protocolVersion: 2, runId: 'run-legacy', finishReason: 'stop' } },
      ]),
    );

    const state = reduceBoltChatStreamEvents(events);

    expect(events[1]).toMatchObject({ event: 'legacy.file.delta', unknown: true });
    expect(state.ignoredUnknownEvents).toEqual(['legacy.file.delta']);
    expect(state.messages[0]?.content).toBe('ok');
  });

  it('ignores unknown events without breaking later message flow', () => {
    const state = reduceBoltChatStreamEvents(parseBoltChatJsonl(fixture('unknown-event.jsonl')));

    expect(state.ignoredUnknownEvents).toEqual(['debug.future-event']);
    expect(state.messages[0]?.content).toBe('Still works');
    expect(state.isLoading).toBe(false);
  });
});

function readFixture(name: string): string {
  const fs = require('node:fs') as typeof import('node:fs');
  const path = require('node:path') as typeof import('node:path');

  return fs.readFileSync(path.join(process.cwd(), 'app/lib/runtime/__fixtures__/bolt-chat-stream-v2', name), 'utf8');
}
