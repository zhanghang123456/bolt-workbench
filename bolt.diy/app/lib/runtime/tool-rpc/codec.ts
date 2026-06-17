import {
  TOOL_RPC_JSONRPC_VERSION,
  TOOL_RPC_METHOD_TOOL_EXECUTE,
  type ToolRpcErrorEnvelope,
  type ToolRpcExecuteRequest,
  type ToolRpcIncomingMessage,
  type ToolRpcOutgoingMessage,
  type ToolRpcProgressNotification,
  type ToolRpcResultEnvelope,
} from './protocol';

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function assertJsonRpcVersion(root: Record<string, unknown>): void {
  if (root.jsonrpc !== TOOL_RPC_JSONRPC_VERSION) {
    throw new Error('Tool RPC jsonrpc must equal 2.0');
  }
}

export function decodeToolRpcMessage(payload: string): ToolRpcIncomingMessage {
  let parsed: unknown;

  try {
    parsed = JSON.parse(payload);
  } catch {
    throw new Error('Tool RPC payload is not valid JSON');
  }

  if (!isObject(parsed)) {
    throw new Error('Tool RPC payload must be an object');
  }

  assertJsonRpcVersion(parsed);

  if (parsed.method !== TOOL_RPC_METHOD_TOOL_EXECUTE) {
    throw new Error(`Unknown Tool RPC method: ${String(parsed.method)}`);
  }

  const request = parsed as unknown as ToolRpcExecuteRequest;
  validateExecuteRequest(request);
  return request;
}

export function encodeToolRpcMessage(message: ToolRpcOutgoingMessage): string {
  return JSON.stringify(message);
}

export function createToolRpcResultEnvelope(result: ToolRpcResultEnvelope['result']): ToolRpcResultEnvelope {
  return {
    jsonrpc: TOOL_RPC_JSONRPC_VERSION,
    id: result.commandId,
    result,
  };
}

export function createToolRpcErrorEnvelope(input: {
  id: string;
  code: number;
  message: string;
  data?: ToolRpcErrorEnvelope['error']['data'];
}): ToolRpcErrorEnvelope {
  return {
    jsonrpc: TOOL_RPC_JSONRPC_VERSION,
    id: input.id,
    error: {
      code: input.code,
      message: input.message,
      data: input.data,
    },
  };
}

export function createToolRpcProgressNotification(
  params: ToolRpcProgressNotification['params'],
): ToolRpcProgressNotification {
  return {
    jsonrpc: TOOL_RPC_JSONRPC_VERSION,
    method: 'tool/progress',
    params,
  };
}

function validateExecuteRequest(request: ToolRpcExecuteRequest): void {
  if (!request.id || typeof request.id !== 'string') {
    throw new Error('Tool RPC request id is required');
  }

  if (!isObject(request.params)) {
    throw new Error('Tool RPC request params are required');
  }

  const params = request.params;

  if (!params.commandId || typeof params.commandId !== 'string') {
    throw new Error('commandId is required');
  }

  if (!params.runId || typeof params.runId !== 'string') {
    throw new Error('runId is required');
  }

  if (typeof params.stepIndex !== 'number' || Number.isNaN(params.stepIndex)) {
    throw new Error('stepIndex is required');
  }

  if (!params.toolCallId || typeof params.toolCallId !== 'string') {
    throw new Error('toolCallId is required');
  }

  if (!params.toolName || typeof params.toolName !== 'string') {
    throw new Error('toolName is required');
  }

  if (!isObject(params.arguments)) {
    throw new Error('arguments must be an object');
  }

  if (typeof params.deadlineMs !== 'number' || Number.isNaN(params.deadlineMs)) {
    throw new Error('deadlineMs is required');
  }
}
