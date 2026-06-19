import { describe, expect, it } from 'vitest';
import {
  createExecutorHeartbeatNotification,
  createExecutorReadyRequest,
  createToolRpcErrorEnvelope,
  createToolRpcProgressNotification,
  createToolRpcResultEnvelope,
  assertToolExecuteRequest,
  decodeToolRpcMessage,
  encodeToolRpcMessage,
} from '~/lib/runtime/tool-rpc/codec';
import { ToolRpcMethod } from '~/lib/runtime/tool-rpc/protocol';

describe('tool-rpc codec', () => {
  it('decodes execute request fixture', () => {
    const decoded = assertToolExecuteRequest(decodeToolRpcMessage(`{
      "jsonrpc":"2.0",
      "id":"run_001:step_2:call_write_001:attempt_1",
      "method":"tool/execute",
      "params":{
        "commandId":"run_001:step_2:call_write_001:attempt_1",
        "runId":"run_001",
        "stepIndex":2,
        "toolCallId":"call_write_001",
        "toolName":"project_write_file",
        "arguments":{"filePath":"src/App.tsx","content":"hello"},
        "deadlineMs":30000
      }
    }`));

    expect(decoded.params.commandId).toBe('run_001:step_2:call_write_001:attempt_1');
    expect(decoded.params.toolName).toBe('project_write_file');
  });

  it('encodes ready, heartbeat, progress, result, and error envelopes', () => {
    const ready = createExecutorReadyRequest('ready-1', {
      protocolVersion: 1,
      runId: 'run-1',
      executorId: 'executor-1',
      supportedTools: ['project_write_file', 'project_read_file', 'project_run_command'],
      heartbeatIntervalMs: 15000,
      clientTimestamp: '2026-06-17T00:00:00Z',
      runtime: {
        kind: 'webcontainer',
      },
    });
    const heartbeat = createExecutorHeartbeatNotification({
      runId: 'run-1',
      executorId: 'executor-1',
      sequence: 1,
      clientTimestamp: '2026-06-17T00:00:05Z',
    });
    const progress = createToolRpcProgressNotification({
      commandId: 'command-1',
      runId: 'run-1',
      stepIndex: 1,
      toolCallId: 'tool-call-1',
      toolName: 'project_run_command',
      stream: 'stdout',
      sequence: 1,
      delta: 'vite building...\n',
    });
    const result = createToolRpcResultEnvelope('command-1', {
      commandId: 'command-1',
      runId: 'run-1',
      stepIndex: 1,
      toolCallId: 'tool-call-1',
      toolName: 'project_run_command',
      status: 'success',
      summary: 'Command exited with code 0',
      data: {
        command: 'npm run build',
        stdoutTail: 'build complete',
      },
    });
    const error = createToolRpcErrorEnvelope({
      id: 'command-2',
      code: -32010,
      message: 'Command exited with non-zero code',
      data: {
        commandId: 'command-2',
        runId: 'run-1',
        stepIndex: 1,
        toolCallId: 'tool-call-2',
        toolName: 'project_run_command',
        errorCode: 'COMMAND_EXIT_NONZERO',
      },
    });

    expect(ready.method).toBe(ToolRpcMethod.ExecutorReady);
    expect(heartbeat.method).toBe(ToolRpcMethod.ExecutorHeartbeat);
    expect(encodeToolRpcMessage(ready)).toContain('"method":"executor/ready"');
    expect(encodeToolRpcMessage(heartbeat)).toContain('"method":"executor/heartbeat"');
    expect(encodeToolRpcMessage(progress)).toContain('"method":"tool/progress"');
    expect(encodeToolRpcMessage(result)).toContain('"status":"success"');
    expect(encodeToolRpcMessage(error)).toContain('"errorCode":"COMMAND_EXIT_NONZERO"');
  });
});
