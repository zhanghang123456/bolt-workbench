import { useCallback, useRef, useState } from 'react';
import {
  BoltChatSseParser,
  createInitialBoltChatStreamState,
  reduceBoltChatStreamEvent,
  type BoltChatStreamEvent,
  type BoltChatStreamState,
} from '~/lib/runtime/bolt-chat-stream';

export interface UseBoltChatStreamOptions {
  api?: string;
  onEvent?: (event: BoltChatStreamEvent) => void;
  onReset?: () => void;
}

export interface StartBoltChatStreamOptions {
  body: unknown;
  headers?: Record<string, string>;
}

export function useBoltChatStream(options: UseBoltChatStreamOptions = {}) {
  const api = options.api ?? '/api/chat';
  const abortControllerRef = useRef<AbortController | null>(null);
  const [state, setState] = useState<BoltChatStreamState>(() => createInitialBoltChatStreamState());
  const [events, setEvents] = useState<BoltChatStreamEvent[]>([]);

  const emitEvents = useCallback(
    (parsed: BoltChatStreamEvent[]) => {
      if (parsed.length === 0) {
        return;
      }

      const retainedEvents = parsed.filter(shouldRetainInEventState);

      // 高频 arguments_delta 只参与即时回调/状态规约，避免长期 React state 膨胀。
      if (retainedEvents.length > 0) {
        setEvents((current) => [...current, ...retainedEvents]);
      }

      setState((current) => parsed.reduce(reduceBoltChatStreamEvent, current));
      parsed.forEach((event) => options.onEvent?.(event));
    },
    [options.onEvent],
  );

  const stop = useCallback(() => {
    abortControllerRef.current?.abort();
    abortControllerRef.current = null;
    setState((current) => ({ ...current, isLoading: false }));
  }, []);

  const start = useCallback(
    async ({ body, headers }: StartBoltChatStreamOptions) => {
      stop();

      const abortController = new AbortController();
      abortControllerRef.current = abortController;
      const parser = new BoltChatSseParser();

      setEvents([]);
      setState(createInitialBoltChatStreamState());
      options.onReset?.();

      const response = await fetch(api, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          ...headers,
        },
        body: JSON.stringify(body),
        signal: abortController.signal,
      });

      if (!response.ok || !response.body) {
        throw new Error(`Chat stream failed: HTTP ${response.status}`);
      }

      const reader = response.body.getReader();
      const decoder = new TextDecoder();

      try {
        while (true) {
          const { done, value } = await reader.read();

          if (done) {
            break;
          }

          emitEvents(parser.push(decoder.decode(value, { stream: true })));
        }

        emitEvents([...parser.push(decoder.decode()), ...parser.flush()]);
      } catch (error) {
        if (abortController.signal.aborted) {
          return;
        }

        throw error;
      } finally {
        reader.releaseLock();

        if (abortControllerRef.current === abortController) {
          abortControllerRef.current = null;
        }
      }
    },
    [api, emitEvents, options, stop],
  );

  return {
    ...state,
    events,
    start,
    stop,
  };
}

function shouldRetainInEventState(event: BoltChatStreamEvent): boolean {
  return event.event !== 'tool.call.delta';
}
