import { describe, expect, it } from 'vitest';
import {
  createJsonRpcErrorResponse,
  createJsonRpcSuccessResponse,
  decodeJsonRpcMessage,
  encodeJsonRpcMessage,
} from '~/lib/runtime/json-rpc/codec';
import { JsonRpcProtocolError } from '~/lib/runtime/json-rpc/errors';

describe('json-rpc codec', () => {
  it('decodes valid request', () => {
    const decoded = decodeJsonRpcMessage('{"jsonrpc":"2.0","id":"1","method":"tool/execute","params":{"k":"v"}}');
    expect('method' in decoded ? decoded.method : '').toBe('tool/execute');
  });

  it('decodes valid notification', () => {
    const decoded = decodeJsonRpcMessage('{"jsonrpc":"2.0","method":"executor/heartbeat","params":{"sequence":1}}');
    expect('method' in decoded ? decoded.method : '').toBe('executor/heartbeat');
  });

  it('decodes valid success response', () => {
    const decoded = decodeJsonRpcMessage('{"jsonrpc":"2.0","id":"1","result":{"status":"ok"}}');
    expect('result' in decoded ? decoded.result : null).toEqual({ status: 'ok' });
  });

  it('decodes valid error response', () => {
    const decoded = decodeJsonRpcMessage('{"jsonrpc":"2.0","id":"1","error":{"code":-32602,"message":"bad"}}');
    expect('error' in decoded ? decoded.error.code : null).toBe(-32602);
  });

  it('rejects invalid id', () => {
    expect(() =>
      decodeJsonRpcMessage('{"jsonrpc":"2.0","id":{},"method":"tool/execute","params":{}}'),
    ).toThrow();
  });

  it('rejects result and error together', () => {
    expect(() =>
      decodeJsonRpcMessage('{"jsonrpc":"2.0","id":"1","result":{},"error":{"code":-1,"message":"bad"}}'),
    ).toThrow(JsonRpcProtocolError);
  });

  it('rejects invalid method', () => {
    expect(() =>
      decodeJsonRpcMessage('{"jsonrpc":"2.0","id":"1","method":"","params":{}}'),
    ).toThrow();
  });

  it('encodes success response', () => {
    expect(encodeJsonRpcMessage(createJsonRpcSuccessResponse('1', { status: 'ok' }))).toContain('"result"');
  });

  it('encodes error response', () => {
    expect(encodeJsonRpcMessage(createJsonRpcErrorResponse('1', -32602, 'bad params'))).toContain('"error"');
  });
});
