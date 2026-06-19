import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { createJsonRpcErrorResponse, createJsonRpcSuccessResponse } from '~/lib/runtime/json-rpc/codec';
import { decodeToolRpcMessage } from '~/lib/runtime/tool-rpc/codec';
import { ToolRpcClient } from '~/lib/runtime/tool-rpc/tool-rpc-client';

class FakeWebSocket extends EventTarget {
  readonly url: string;
  readyState: number = WebSocket.CONNECTING;
  readonly sent: string[] = [];
  closeCount = 0;

  constructor(url: string) {
    super();
    this.url = url;
  }

  send(payload: string) {
    this.sent.push(payload);
  }

  close(code = 1000, reason = '') {
    this.closeCount += 1;
    this.readyState = WebSocket.CLOSED;
    this.dispatchEvent(new CloseEvent('close', { code, reason }));
  }

  open() {
    this.readyState = WebSocket.OPEN;
    this.dispatchEvent(new Event('open'));
  }

  emitMessage(payload: string) {
    this.dispatchEvent(new MessageEvent('message', { data: payload }));
  }
}

const READY_RESULT = {
  status: 'ready',
  protocolVersion: 1,
  runId: 'run-1',
  executorId: 'executor-1',
  serverHeartbeatTimeoutMs: 45_000,
  registeredAt: '2026-06-17T00:00:00Z',
};

function buildToolExecutePayload(commandId = 'command-1'): string {
  return JSON.stringify({
    jsonrpc: '2.0',
    id: 'request-1',
    method: 'tool/execute',
    params: {
      commandId,
      runId: 'run-1',
      stepIndex: 1,
      toolCallId: 'tool-call-1',
      toolName: 'project_write_file',
      arguments: {
        filePath: 'src/App.tsx',
        content: 'hello',
      },
      deadlineMs: 30_000,
    },
  });
}

async function flushTasks(): Promise<void> {
  await Promise.resolve();
  await Promise.resolve();
}

async function connectAndReady(client: ToolRpcClient, getSocket: () => FakeWebSocket | undefined) {
  client.connect('run-1');
  const socket = getSocket();
  if (!socket) {
    throw new Error('expected socket to be created');
  }
  socket.open();
  await flushTasks();

  const readyRequest = decodeToolRpcMessage(socket.sent[0]);
  if (!('id' in readyRequest)) {
    throw new Error('expected ready request');
  }

  socket.emitMessage(JSON.stringify(createJsonRpcSuccessResponse(readyRequest.id, READY_RESULT)));
  await flushTasks();

  return readyRequest;
}

describe('tool-rpc client', () => {
  beforeEach(() => {
    vi.useFakeTimers();
  });

  afterEach(() => {
    vi.useRealTimers();
  });

  it('open sends executor/ready request without runId query param', async () => {
    let socket: FakeWebSocket | undefined;
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute: vi.fn(),
      },
    });

    client.connect('run-1');
    socket!.open();
    await flushTasks();

    expect(socket!.url).toBe('ws://example.test/api/chat/tool-rpc');
    expect(socket!.url.includes('runId=')).toBe(false);
    const readyRequest = decodeToolRpcMessage(socket!.sent[0]);
    expect('method' in readyRequest ? readyRequest.method : '').toBe('executor/ready');
  });

  it('ready success starts heartbeat and emits connected lifecycle event', async () => {
    let socket: FakeWebSocket | undefined;
    const onLifecycleEvent = vi.fn();
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      heartbeatMs: 5_000,
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute: vi.fn(),
      },
      onLifecycleEvent,
    });

    await connectAndReady(client, () => socket);

    expect(onLifecycleEvent).toHaveBeenCalledWith({
      type: 'connected',
      runId: 'run-1',
      attempt: 1,
    });

    vi.advanceTimersByTime(5_000);
    const heartbeat = decodeToolRpcMessage(socket!.sent[1]);
    expect('method' in heartbeat ? heartbeat.method : '').toBe('executor/heartbeat');
  });

  it('tracks active run state across connect lifecycle', async () => {
    let socket: FakeWebSocket | undefined;
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute: vi.fn(),
      },
    });

    client.connect('run-1');
    expect(client.getRunId()).toBe('run-1');
    expect(client.getConnectionState()).toBe('connecting');
    expect(client.isActiveForRun('run-1')).toBe(true);

    socket!.open();
    await flushTasks();
    expect(client.getConnectionState()).toBe('connecting');

    const readyRequest = decodeToolRpcMessage(socket!.sent[0]);
    if (!('id' in readyRequest)) {
      throw new Error('expected ready request');
    }

    socket!.emitMessage(JSON.stringify(createJsonRpcSuccessResponse(readyRequest.id, READY_RESULT)));
    await flushTasks();

    expect(client.getConnectionState()).toBe('connected');
    expect(client.isActiveForRun('run-1')).toBe(true);

    client.disconnect();
    expect(client.getConnectionState()).toBe('disconnected');
    expect(client.isActiveForRun('run-1')).toBe(false);
  });

  it('ready error closes socket', async () => {
    let socket: FakeWebSocket | undefined;
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute: vi.fn(),
      },
    });

    client.connect('run-1');
    socket!.open();
    await flushTasks();

    const readyRequest = decodeToolRpcMessage(socket!.sent[0]);
    if (!('id' in readyRequest)) {
      throw new Error('expected ready request');
    }

    socket!.emitMessage(
      JSON.stringify(
        createJsonRpcErrorResponse(readyRequest.id, -32602, 'invalid ready params', {
          runId: 'run-1',
        }),
      ),
    );
    await flushTasks();

    expect(socket!.closeCount).toBe(1);
  });

  it('executor exception returns JSON-RPC error', async () => {
    let socket: FakeWebSocket | undefined;
    const execute = vi.fn().mockRejectedValue(new Error('executor boom'));
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute,
      },
    });

    await connectAndReady(client, () => socket);

    socket!.emitMessage(buildToolExecutePayload());
    await flushTasks();

    expect(execute).toHaveBeenCalledTimes(1);
    const finalResponse = decodeToolRpcMessage(socket!.sent[1]);

    if (!('error' in finalResponse)) {
      throw new Error('expected error response');
    }

    expect(finalResponse.id).toBe('request-1');
    expect(finalResponse.error.code).toBe(-32603);
    expect(finalResponse.error.message).toBe('executor boom');
    expect(finalResponse.error.data).toMatchObject({
      commandId: 'command-1',
      runId: 'run-1',
      stepIndex: 1,
      toolCallId: 'tool-call-1',
      toolName: 'project_write_file',
      errorCode: 'EXECUTOR_EXCEPTION',
    });
  });

  it('duplicate commandId ignored', async () => {
    let socket: FakeWebSocket | undefined;
    const execute = vi.fn().mockImplementation(async (request) => ({
      envelope: createJsonRpcSuccessResponse(request.id, {
        commandId: request.params.commandId,
        runId: request.params.runId,
        stepIndex: request.params.stepIndex,
        toolCallId: request.params.toolCallId,
        toolName: request.params.toolName,
        status: 'success',
        summary: 'done',
      }),
    }));
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute,
      },
    });

    await connectAndReady(client, () => socket);

    const requestPayload = buildToolExecutePayload();
    socket!.emitMessage(requestPayload);
    await flushTasks();

    socket!.emitMessage(requestPayload);
    await flushTasks();

    expect(execute).toHaveBeenCalledTimes(1);
    expect(socket!.sent).toHaveLength(2);

    const finalResponse = decodeToolRpcMessage(socket!.sent[1]);
    expect('id' in finalResponse ? finalResponse.id : null).toBe('request-1');
  });

  it('tool/cancel aborts inflight command', async () => {
    let socket: FakeWebSocket | undefined;
    let capturedSignal: AbortSignal | undefined;
    const execute = vi.fn().mockImplementation(
      (_request, context) =>
        new Promise((_resolve, reject) => {
          capturedSignal = context.signal;
          context.signal?.addEventListener(
            'abort',
            () => {
              reject(context.signal?.reason ?? new DOMException('The operation was aborted', 'AbortError'));
            },
            { once: true },
          );
        }),
    );
    const client = new ToolRpcClient({
      url: 'ws://example.test/api/chat/tool-rpc',
      socketFactory: (url) => {
        socket = new FakeWebSocket(url);
        return socket as unknown as WebSocket;
      },
      executor: {
        whenReady: vi.fn().mockResolvedValue(undefined),
        execute,
      },
    });

    await connectAndReady(client, () => socket);

    socket!.emitMessage(buildToolExecutePayload());
    await flushTasks();

    socket!.emitMessage(
      JSON.stringify({
        jsonrpc: '2.0',
        method: 'tool/cancel',
        params: {
          runId: 'run-1',
          commandIds: ['command-1'],
          reason: 'cancelled',
        },
      }),
    );
    await flushTasks();

    expect(execute).toHaveBeenCalledTimes(1);
    expect(capturedSignal?.aborted).toBe(true);
    expect(socket!.sent).toHaveLength(1);
  });
});
