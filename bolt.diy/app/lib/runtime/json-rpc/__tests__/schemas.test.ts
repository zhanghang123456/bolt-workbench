import { describe, expect, it } from 'vitest';
import {
  JsonRpcErrorResponseSchema,
  JsonRpcNotificationSchema,
  JsonRpcRequestSchema,
  JsonRpcSuccessResponseSchema,
} from '~/lib/runtime/json-rpc/schemas';

describe('json-rpc schemas', () => {
  it('accepts valid request', () => {
    expect(() =>
      JsonRpcRequestSchema.parse({ jsonrpc: '2.0', id: '1', method: 'tool/execute', params: {} }),
    ).not.toThrow();
  });

  it('accepts valid notification', () => {
    expect(() =>
      JsonRpcNotificationSchema.parse({ jsonrpc: '2.0', method: 'executor/heartbeat', params: {} }),
    ).not.toThrow();
  });

  it('accepts valid success response', () => {
    expect(() =>
      JsonRpcSuccessResponseSchema.parse({ jsonrpc: '2.0', id: '1', result: {} }),
    ).not.toThrow();
  });

  it('accepts valid error response', () => {
    expect(() =>
      JsonRpcErrorResponseSchema.parse({ jsonrpc: '2.0', id: '1', error: { code: -32602, message: 'bad' } }),
    ).not.toThrow();
  });
});
