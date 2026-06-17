import { createScopedLogger } from '~/utils/logger';
import {
  decodeToolRpcMessage,
  encodeToolRpcMessage,
} from './codec';
import {
  type ToolRpcClientOptions,
  type ToolRpcExecutionContext,
  type ToolRpcFinalEnvelope,
  type ToolRpcProgressNotification,
} from './protocol';

const logger = createScopedLogger('ToolRpcClient');

const DEFAULT_RECONNECT_DELAY_MS = 1_500;

function defaultSocketFactory(url: string): WebSocket {
  return new WebSocket(url);
}

function resolveWebSocketUrl(url: string): string {
  if (/^wss?:\/\//i.test(url)) {
    return url;
  }

  if (typeof window === 'undefined') {
    return url;
  }

  const protocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
  return new URL(url, `${protocol}//${window.location.host}`).toString();
}

export class ToolRpcClient {
  #options: Required<Pick<ToolRpcClientOptions, 'heartbeatMs' | 'reconnectDelayMs' | 'socketFactory' | 'supportedTools'>> &
    Omit<ToolRpcClientOptions, 'heartbeatMs' | 'reconnectDelayMs' | 'socketFactory' | 'supportedTools'>;
  #runId?: string;
  #socket: WebSocket | null = null;
  #heartbeatId: ReturnType<typeof setInterval> | null = null;
  #reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  #connectAttempt = 0;
  #completedCommandIds = new Set<string>();
  #inflightCommands = new Set<string>();
  #closedManually = false;

  constructor(options: ToolRpcClientOptions) {
    this.#options = {
      ...options,
      heartbeatMs: options.heartbeatMs ?? 0,
      reconnectDelayMs: options.reconnectDelayMs ?? DEFAULT_RECONNECT_DELAY_MS,
      socketFactory: options.socketFactory ?? defaultSocketFactory,
      supportedTools: options.supportedTools ?? ['project_write_file', 'project_run_command'],
    };
  }

  connect(runId: string): void {
    this.disconnect();
    this.#closedManually = false;
    this.#runId = runId;
    this.#connectAttempt = 0;
    this.#completedCommandIds.clear();
    this.#inflightCommands.clear();
    this.#openSocket();
  }

  disconnect(): void {
    this.#closedManually = true;
    this.#clearHeartbeat();
    this.#clearReconnect();
    this.#socket?.close();
    this.#socket = null;
    this.#options.executor.abortAll?.();
  }

  #openSocket(): void {
    const runId = this.#runId;
    if (!runId) {
      return;
    }

    this.#connectAttempt += 1;
    const socketUrl = resolveWebSocketUrl(
      this.#options.url ?? `/api/chat/tool-rpc?runId=${encodeURIComponent(runId)}`,
    );
    const socket = this.#options.socketFactory(socketUrl);
    this.#socket = socket;

    socket.addEventListener('open', () => {
      logger.debug('Tool RPC socket connected', { runId, attempt: this.#connectAttempt });
      this.#options.onLifecycleEvent?.({
        type: 'connected',
        runId,
        attempt: this.#connectAttempt,
      });
      void this.#options.executor.whenReady();
    });

    socket.addEventListener('message', (event) => {
      void this.#handleMessage(String(event.data ?? ''));
    });

    socket.addEventListener('close', (event) => {
      this.#clearHeartbeat();
      this.#socket = null;
      this.#options.onLifecycleEvent?.({
        type: 'disconnected',
        runId,
        reason: event.reason || `close:${String(event.code)}`,
      });

      if (!this.#closedManually) {
        this.#scheduleReconnect();
      }
    });

    socket.addEventListener('error', (event) => {
      this.#options.onLifecycleEvent?.({
        type: 'error',
        runId,
        error: event,
      });
    });
  }

  #startHeartbeat(): void {
    this.#clearHeartbeat();
  }

  #clearHeartbeat(): void {
    if (this.#heartbeatId) {
      clearInterval(this.#heartbeatId);
      this.#heartbeatId = null;
    }
  }

  #scheduleReconnect(): void {
    const runId = this.#runId;
    if (!runId) {
      return;
    }

    this.#clearReconnect();
    this.#options.onLifecycleEvent?.({
      type: 'reconnecting',
      runId,
      attempt: this.#connectAttempt + 1,
    });

    this.#reconnectTimer = setTimeout(() => {
      this.#openSocket();
    }, this.#options.reconnectDelayMs);
  }

  #clearReconnect(): void {
    if (this.#reconnectTimer) {
      clearTimeout(this.#reconnectTimer);
      this.#reconnectTimer = null;
    }
  }

  async #handleMessage(payload: string): Promise<void> {
    const request = decodeToolRpcMessage(payload);

    if (this.#completedCommandIds.has(request.params.commandId) || this.#inflightCommands.has(request.params.commandId)) {
      return;
    }

    this.#inflightCommands.add(request.params.commandId);
    const progressSender = (notification: ToolRpcProgressNotification) => {
      this.#sendRaw(notification);
      this.#options.onProgress?.(notification);
    };

    try {
      const executionContext: ToolRpcExecutionContext = {
        onProgress: progressSender,
      };
      const result = await this.#options.executor.execute(request, executionContext);
      this.#completedCommandIds.add(request.params.commandId);
      this.#sendFinal(result.envelope);
    } finally {
      this.#inflightCommands.delete(request.params.commandId);
    }
  }

  #sendFinal(envelope: ToolRpcFinalEnvelope): void {
    this.#sendRaw(envelope);
    this.#options.onFinal?.(envelope);
  }

  #sendRaw(message: object): void {
    if (!this.#socket || this.#socket.readyState !== WebSocket.OPEN) {
      return;
    }

    this.#socket.send(encodeToolRpcMessage(message as any));
  }
}
