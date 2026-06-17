export const TOOL_RPC_JSONRPC_VERSION = '2.0' as const;

export const TOOL_RPC_METHOD_TOOL_EXECUTE = 'tool/execute' as const;
export const TOOL_RPC_METHOD_TOOL_PROGRESS = 'tool/progress' as const;

export type ToolRpcToolName = 'project_write_file' | 'project_run_command';

export interface ToolRpcExecuteArguments {
  [key: string]: unknown;
}

export interface ToolRpcExecuteParams {
  commandId: string;
  runId: string;
  stepIndex: number;
  toolCallId: string;
  toolName: string;
  arguments: ToolRpcExecuteArguments;
  deadlineMs: number;
}

export interface ToolRpcExecuteRequest {
  jsonrpc: typeof TOOL_RPC_JSONRPC_VERSION;
  id: string;
  method: typeof TOOL_RPC_METHOD_TOOL_EXECUTE;
  params: ToolRpcExecuteParams;
}

export type ToolRpcProgressStream = 'stdout' | 'stderr';

export interface ToolRpcProgressParams {
  commandId: string;
  runId: string;
  stepIndex: number;
  toolCallId: string;
  toolName: string;
  stream: ToolRpcProgressStream;
  sequence: number;
  delta: string;
}

export interface ToolRpcProgressNotification {
  jsonrpc: typeof TOOL_RPC_JSONRPC_VERSION;
  method: typeof TOOL_RPC_METHOD_TOOL_PROGRESS;
  params: ToolRpcProgressParams;
}

export interface ToolRpcResultData {
  command?: string;
  filePath?: string;
  stdoutTail?: string;
  stderrTail?: string;
  exitCode?: number;
  durationMs?: number;
  bytes?: number;
  lines?: number;
  sha256?: string;
  effectiveCwd?: string;
  failedFiles?: string[];
  reason?: string;
}

export interface ToolRpcResultPayload {
  commandId: string;
  runId: string;
  stepIndex: number;
  toolCallId: string;
  toolName: string;
  status: 'success' | 'error' | 'timeout' | 'cancelled';
  summary: string;
  data?: ToolRpcResultData;
}

export interface ToolRpcResultEnvelope {
  jsonrpc: typeof TOOL_RPC_JSONRPC_VERSION;
  id: string;
  result: ToolRpcResultPayload;
}

export interface ToolRpcErrorData extends ToolRpcResultData {
  commandId?: string;
  runId?: string;
  stepIndex?: number;
  toolCallId?: string;
  toolName?: string;
  errorCode?: string;
  summary?: string;
}

export interface ToolRpcErrorObject {
  code: number;
  message: string;
  data?: ToolRpcErrorData;
}

export interface ToolRpcErrorEnvelope {
  jsonrpc: typeof TOOL_RPC_JSONRPC_VERSION;
  id: string;
  error: ToolRpcErrorObject;
}

export type ToolRpcIncomingMessage = ToolRpcExecuteRequest;

export type ToolRpcOutgoingMessage =
  | ToolRpcProgressNotification
  | ToolRpcResultEnvelope
  | ToolRpcErrorEnvelope;

export type ToolRpcFinalEnvelope = ToolRpcResultEnvelope | ToolRpcErrorEnvelope;

export interface ToolRpcExecutionContext {
  onProgress: (notification: ToolRpcProgressNotification) => void;
  signal?: AbortSignal;
}

export interface ToolRpcExecutionResult {
  envelope: ToolRpcFinalEnvelope;
}

export type ToolRpcClientLifecycleEvent =
  | {
      type: 'connected';
      runId: string;
      attempt: number;
    }
  | {
      type: 'disconnected';
      runId: string;
      reason?: string;
    }
  | {
      type: 'reconnecting';
      runId: string;
      attempt: number;
    }
  | {
      type: 'error';
      runId: string;
      error: Event | Error;
    };

export interface ToolRpcClientOptions {
  executor: {
    whenReady: () => Promise<void>;
    execute: (request: ToolRpcExecuteRequest, context: ToolRpcExecutionContext) => Promise<ToolRpcExecutionResult>;
    abortAll?: () => void;
  };
  heartbeatMs?: number;
  reconnectDelayMs?: number;
  socketFactory?: (url: string) => WebSocket;
  supportedTools?: ToolRpcToolName[];
  url?: string;
  onLifecycleEvent?: (event: ToolRpcClientLifecycleEvent) => void;
  onProgress?: (notification: ToolRpcProgressNotification) => void;
  onFinal?: (envelope: ToolRpcFinalEnvelope) => void;
}
