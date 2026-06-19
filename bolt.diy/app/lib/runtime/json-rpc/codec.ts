import type {
  JsonRpcErrorResponse,
  JsonRpcId,
  JsonRpcMessage,
  JsonRpcNotification,
  JsonRpcRequest,
  JsonRpcSuccessResponse,
} from './protocol';
import { JsonRpcErrorCodes, JsonRpcProtocolError } from './errors';
import {
  JsonRpcErrorResponseSchema,
  JsonRpcNotificationSchema,
  JsonRpcRequestSchema,
  JsonRpcSuccessResponseSchema,
} from './schemas';

function isObject(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

export function decodeJsonRpcMessage(payload: string): JsonRpcMessage {
  let parsed: unknown;

  try {
    parsed = JSON.parse(payload);
  } catch {
    throw new JsonRpcProtocolError(JsonRpcErrorCodes.ParseError, 'Invalid JSON');
  }

  if (!isObject(parsed)) {
    throw new JsonRpcProtocolError(JsonRpcErrorCodes.InvalidRequest, 'JSON-RPC payload must be object');
  }

  if ('method' in parsed) {
    if ('id' in parsed) {
      return JsonRpcRequestSchema.parse(parsed);
    }
    return JsonRpcNotificationSchema.parse(parsed);
  }

  if ('result' in parsed && 'error' in parsed) {
    throw new JsonRpcProtocolError(
      JsonRpcErrorCodes.InvalidRequest,
      'JSON-RPC response must contain exactly one of result or error',
    );
  }

  if ('result' in parsed) {
    return JsonRpcSuccessResponseSchema.parse(parsed) as JsonRpcSuccessResponse;
  }

  if ('error' in parsed) {
    return JsonRpcErrorResponseSchema.parse(parsed) as JsonRpcErrorResponse;
  }

  throw new JsonRpcProtocolError(JsonRpcErrorCodes.InvalidRequest, 'Unknown JSON-RPC payload shape');
}

export function encodeJsonRpcMessage(message: JsonRpcMessage): string {
  return JSON.stringify(message);
}

export function createJsonRpcSuccessResponse<TResult>(id: JsonRpcId | null, result: TResult): JsonRpcSuccessResponse<TResult> {
  const response: JsonRpcSuccessResponse<TResult> = {
    jsonrpc: '2.0',
    id,
    result,
  };
  return response;
}

export function createJsonRpcErrorResponse<TData>(
  id: JsonRpcId | null,
  code: number,
  message: string,
  data?: TData,
): JsonRpcErrorResponse<TData> {
  return {
    jsonrpc: '2.0',
    id,
    error: {
      code,
      message,
      data,
    },
  };
}

export function createJsonRpcNotification<TParams>(method: string, params?: TParams): JsonRpcNotification<TParams> {
  return {
    jsonrpc: '2.0',
    method,
    params,
  };
}

export function createJsonRpcRequest<TParams>(id: JsonRpcId, method: string, params?: TParams): JsonRpcRequest<TParams> {
  return {
    jsonrpc: '2.0',
    id,
    method,
    params,
  };
}
