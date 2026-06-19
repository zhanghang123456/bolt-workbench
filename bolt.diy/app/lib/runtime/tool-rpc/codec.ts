import {
  ToolRpcMethod,
  type ExecutorHeartbeatNotification,
  type ExecutorHeartbeatParams,
  type ExecutorReadyParams,
  type ExecutorReadyRequest,
  type ToolRpcErrorEnvelope,
  type ToolRpcExecuteRequest,
  type ToolRpcJsonRpcId,
  type ToolRpcCancelNotification,
  type ToolCancelParams,
  type ToolRpcOutgoingMessage,
  type ToolRpcProgressNotification,
  type ToolRpcResultEnvelope,
} from './protocol';
import {
  createJsonRpcErrorResponse,
  createJsonRpcNotification,
  createJsonRpcRequest,
  createJsonRpcSuccessResponse,
  decodeJsonRpcMessage as decodeJsonRpcMessageCore,
  encodeJsonRpcMessage,
} from '../json-rpc/codec';
import { JsonRpcErrorCodes, JsonRpcProtocolError } from '../json-rpc/errors';
import type { JsonRpcMessage } from '../json-rpc/protocol';

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function decodeToolRpcMessage(payload: string): JsonRpcMessage {
  return decodeJsonRpcMessageCore(payload);
}

export function encodeToolRpcMessage(message: ToolRpcOutgoingMessage): string {
  return encodeJsonRpcMessage(message);
}

export function createExecutorReadyRequest(id: ToolRpcJsonRpcId, params: ExecutorReadyParams): ExecutorReadyRequest {
  return createJsonRpcRequest(id, ToolRpcMethod.ExecutorReady, params) as ExecutorReadyRequest;
}

export function createExecutorHeartbeatNotification(params: ExecutorHeartbeatParams): ExecutorHeartbeatNotification {
  return createJsonRpcNotification(ToolRpcMethod.ExecutorHeartbeat, params) as ExecutorHeartbeatNotification;
}

export function createToolRpcResultEnvelope(
  id: ToolRpcJsonRpcId,
  result: ToolRpcResultEnvelope['result'],
): ToolRpcResultEnvelope {
  return createJsonRpcSuccessResponse(id, result);
}

export function createToolRpcErrorEnvelope(input: {
  id: ToolRpcJsonRpcId | null;
  code: number;
  message: string;
  data?: ToolRpcErrorEnvelope['error']['data'];
}): ToolRpcErrorEnvelope {
  return createJsonRpcErrorResponse(input.id, input.code, input.message, input.data);
}

export function createToolRpcProgressNotification(
  params: ToolRpcProgressNotification['params'],
): ToolRpcProgressNotification {
  return createJsonRpcNotification(ToolRpcMethod.ToolProgress, params) as ToolRpcProgressNotification;
}

export function createToolCancelNotification(params: ToolCancelParams): ToolRpcCancelNotification {
  return createJsonRpcNotification(ToolRpcMethod.ToolCancel, params) as ToolRpcCancelNotification;
}

export function assertToolExecuteRequest(message: JsonRpcMessage): ToolRpcExecuteRequest {
  if (!('method' in message) || !('id' in message) || message.method !== ToolRpcMethod.ToolExecute) {
    throw new JsonRpcProtocolError(JsonRpcErrorCodes.InvalidRequest, 'Expected tool/execute request');
  }
  const request = message as ToolRpcExecuteRequest;
  validateExecuteRequest(request);
  return request;
}

function validateExecuteRequest(request: ToolRpcExecuteRequest): void {
  if ((typeof request.id !== 'string' && typeof request.id !== 'number') || request.id === '') {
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
