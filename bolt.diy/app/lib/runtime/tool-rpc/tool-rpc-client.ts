import { createScopedLogger } from '~/utils/logger';
import {
  assertToolExecuteRequest,
  createExecutorHeartbeatNotification,
  createExecutorReadyRequest,
  createToolRpcErrorEnvelope,
  decodeToolRpcMessage,
  encodeToolRpcMessage,
} from './codec';
import {
  ToolRpcMethod,
  type ToolRpcClientConnectionState,
  type ToolRpcCancelNotification,
  type ToolRpcClientOptions,
  type ToolRpcExecutionContext,
  type ToolRpcFinalEnvelope,
  type ToolRpcProgressNotification,
} from './protocol';

const logger = createScopedLogger('ToolRpcClient');

const DEFAULT_RECONNECT_DELAY_MS = 1_500;
const DEFAULT_HEARTBEAT_MS = 15_000;

function createExecutorId(): string {
  const randomId = globalThis.crypto?.randomUUID?.() ?? `${Date.now()}-${Math.random().toString(16).slice(2)}`;
  return `executor-${randomId}`;
}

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
  #inflightCommands = new Map<string, AbortController>();
  #closedManually = false;
  #suppressReconnect = false;
  #ready = false;
  #readyRequestId: string | number | null = null;
  #heartbeatSequence = 0;
  #executorId = createExecutorId();
  #connectionState: ToolRpcClientConnectionState = 'idle';

  constructor(options: ToolRpcClientOptions) {
    this.#options = {
      ...options,
      heartbeatMs: options.heartbeatMs ?? DEFAULT_HEARTBEAT_MS,
      reconnectDelayMs: options.reconnectDelayMs ?? DEFAULT_RECONNECT_DELAY_MS,
      socketFactory: options.socketFactory ?? defaultSocketFactory,
      supportedTools: options.supportedTools ?? ['project_write_file', 'project_read_file', 'project_run_command'],
    };
  }

  connect(runId: string): void {
    this.disconnect();
    this.#closedManually = false;
    this.#runId = runId;
    this.#connectAttempt = 0;
    this.#completedCommandIds.clear();
    this.#inflightCommands.clear();
    this.#ready = false;
    this.#readyRequestId = null;
    this.#heartbeatSequence = 0;
    this.#executorId = createExecutorId();
    this.#connectionState = 'connecting';
    this.#openSocket();
  }

  disconnect(): void {
    this.#closedManually = true;
    this.#suppressReconnect = true;
    this.#clearHeartbeat();
    this.#clearReconnect();
    this.#ready = false;
    this.#readyRequestId = null;
    this.#abortInflightCommands();
    this.#socket?.close();
    this.#socket = null;
    this.#options.executor.abortAll?.();
    this.#connectionState = 'disconnected';
  }

  getRunId(): string | undefined {
    return this.#runId;
  }

  getConnectionState(): ToolRpcClientConnectionState {
    return this.#connectionState;
  }

  isActiveForRun(runId: string): boolean {
    return this.#runId === runId && ['connecting', 'connected', 'reconnecting'].includes(this.#connectionState);
  }

  #openSocket(): void {
    const runId = this.#runId;
    if (!runId) {
      return;
    }

    this.#connectAttempt += 1;
    const socketUrl = resolveWebSocketUrl(this.#options.url ?? '/api/chat/tool-rpc');
    const socket = this.#options.socketFactory(socketUrl);
    this.#socket = socket;
    this.#ready = false;
    this.#readyRequestId = null;
    this.#heartbeatSequence = 0;

    socket.addEventListener('open', () => {
      logger.debug('Tool RPC socket connected', { runId, attempt: this.#connectAttempt });
      void this.#sendReady();
    });

    socket.addEventListener('message', (event) => {
      void this.#handleMessage(String(event.data ?? ''));
    });

    socket.addEventListener('close', (event) => {
      this.#clearHeartbeat();
      this.#abortInflightCommands();
      this.#socket = null;
      this.#connectionState = 'disconnected';
      this.#options.onLifecycleEvent?.({
        type: 'disconnected',
        runId,
        reason: event.reason || `close:${String(event.code)}`,
      });

      const shouldReconnect = !this.#closedManually && !this.#suppressReconnect;
      this.#suppressReconnect = false;

      if (shouldReconnect) {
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

  async #sendReady(): Promise<void> {
    const runId = this.#runId;
    const socket = this.#socket;

    if (!runId || !socket || socket.readyState !== WebSocket.OPEN) {
      return;
    }

    this.#options.onLifecycleEvent?.({
      type: 'preparing',
      runId,
      attempt: this.#connectAttempt,
    });
    try {
      await this.#options.executor.whenReady();
    } catch (error) {
      this.#options.onLifecycleEvent?.({
        type: 'error',
        runId,
        error: error instanceof Error ? error : new Error('Executor is not ready'),
      });
      this.#suppressReconnect = true;
      socket.close();
      return;
    }

    const requestId = `${runId}:ready:${this.#connectAttempt}:${Date.now()}`;
    this.#readyRequestId = requestId;
    this.#options.onLifecycleEvent?.({
      type: 'ready_requested',
      runId,
      attempt: this.#connectAttempt,
    });
    this.#sendRaw(
      createExecutorReadyRequest(requestId, {
        protocolVersion: 1,
        runId,
        executorId: this.#executorId,
        supportedTools: this.#options.supportedTools,
        heartbeatIntervalMs: this.#options.heartbeatMs,
        clientTimestamp: new Date().toISOString(),
        runtime: {
          kind: 'webcontainer',
        },
      }),
    );
  }

  #startHeartbeat(): void {
    this.#clearHeartbeat();
    if (!this.#runId || !this.#ready || this.#options.heartbeatMs <= 0) {
      return;
    }
    this.#heartbeatId = setInterval(() => {
      if (!this.#socket || this.#socket.readyState !== WebSocket.OPEN) {
        return;
      }
      this.#heartbeatSequence += 1;
      this.#sendRaw(
        createExecutorHeartbeatNotification({
          runId: this.#runId!,
          executorId: this.#executorId,
          sequence: this.#heartbeatSequence,
          clientTimestamp: new Date().toISOString(),
        }),
      );
    }, this.#options.heartbeatMs);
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
    this.#connectionState = 'reconnecting';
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
    const message = decodeToolRpcMessage(payload);

    if ('result' in message || 'error' in message) {
      this.#handleResponse(message as ToolRpcFinalEnvelope);
      return;
    }

    if ('method' in message && !('id' in message)) {
      if (message.method === ToolRpcMethod.ToolCancel) {
        this.#handleCancelNotification(message as ToolRpcCancelNotification);
      }
      return;
    }

    const request = assertToolExecuteRequest(message);
    if (!this.#ready || this.#completedCommandIds.has(request.params.commandId) || this.#inflightCommands.has(request.params.commandId)) {
      return;
    }

    const abortController = new AbortController();
    this.#inflightCommands.set(request.params.commandId, abortController);
    const progressSender = (notification: ToolRpcProgressNotification) => {
      if (abortController.signal.aborted) {
        return;
      }
      this.#sendRaw(notification);
      this.#options.onProgress?.(notification);
    };

    try {
      const executionContext: ToolRpcExecutionContext = {
        onProgress: progressSender,
        signal: abortController.signal,
      };
      const result = await this.#options.executor.execute(request, executionContext);
      if (abortController.signal.aborted) {
        return;
      }
      this.#completedCommandIds.add(request.params.commandId);
      this.#sendFinal(result.envelope);
    } catch (error) {
      if (abortController.signal.aborted) {
        return;
      }
      this.#completedCommandIds.add(request.params.commandId);
      this.#sendFinal(
        createToolRpcErrorEnvelope({
          id: request.id,
          code: -32603,
          message: error instanceof Error ? error.message : 'Tool RPC executor failed',
          data: {
            commandId: request.params.commandId,
            runId: request.params.runId,
            stepIndex: request.params.stepIndex,
            toolCallId: request.params.toolCallId,
            toolName: request.params.toolName,
            errorCode: 'EXECUTOR_EXCEPTION',
          },
        }),
      );
    } finally {
      this.#inflightCommands.delete(request.params.commandId);
    }
  }

  #handleCancelNotification(notification: ToolRpcCancelNotification): void {
    const runId = this.#runId;
    const params = notification.params;

    if (!runId || params.runId !== runId || !Array.isArray(params.commandIds) || params.commandIds.length === 0) {
      return;
    }

    const matchingCommandIds = params.commandIds.filter((commandId) => this.#inflightCommands.has(commandId));
    if (matchingCommandIds.length === 0) {
      return;
    }

    logger.debug('Cancelling inflight Tool RPC commands', {
      runId,
      commandIds: matchingCommandIds,
      reason: params.reason,
    });

    this.#abortInflightCommands(matchingCommandIds);
  }

  #abortInflightCommands(commandIds?: Iterable<string>): void {
    const targetCommandIds = commandIds ? Array.from(new Set(commandIds)) : Array.from(this.#inflightCommands.keys());

    for (const commandId of targetCommandIds) {
      const abortController = this.#inflightCommands.get(commandId);
      if (!abortController || abortController.signal.aborted) {
        continue;
      }

      this.#completedCommandIds.add(commandId);
      abortController.abort();
    }
  }

  #handleResponse(message: ToolRpcFinalEnvelope): void {
    const runId = this.#runId;

    if (!runId || this.#readyRequestId == null || message.id !== this.#readyRequestId) {
      return;
    }

    this.#readyRequestId = null;

    if ('result' in message) {
      this.#ready = true;
      this.#connectionState = 'connected';
      this.#startHeartbeat();
      this.#options.onLifecycleEvent?.({
        type: 'connected',
        runId,
        attempt: this.#connectAttempt,
      });
      return;
    }

    this.#ready = false;
    this.#connectionState = 'disconnected';
    this.#options.onLifecycleEvent?.({
      type: 'error',
      runId,
      error: new Error(message.error.message),
    });
    this.#suppressReconnect = true;
    this.#socket?.close();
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
