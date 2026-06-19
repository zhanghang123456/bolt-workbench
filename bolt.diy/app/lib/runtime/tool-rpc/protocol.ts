import type {
  JsonRpcErrorResponse,
  JsonRpcId,
  JsonRpcNotification,
  JsonRpcRequest,
  JsonRpcSuccessResponse,
} from '../json-rpc/protocol';

export const ToolRpcMethod = {
  ExecutorReady: 'executor/ready',
  ExecutorHeartbeat: 'executor/heartbeat',
  ToolExecute: 'tool/execute',
  ToolProgress: 'tool/progress',
  ToolCancel: 'tool/cancel',
} as const;

export type ToolRpcToolName = 'project_write_file' | 'project_read_file' | 'project_run_command';

export interface ExecutorReadyParams {
  protocolVersion: 1;
  runId: string;
  executorId: string;
  supportedTools: ToolRpcToolName[];
  heartbeatIntervalMs: number;
  clientTimestamp: string;
  runtime: {
    kind: 'webcontainer';
  };
}

export type ExecutorReadyRequest = JsonRpcRequest<ExecutorReadyParams> & { params: ExecutorReadyParams };

export interface ExecutorReadyResult {
  status: string;
  protocolVersion: number;
  runId: string;
  executorId: string;
  serverHeartbeatTimeoutMs: number;
  registeredAt: string;
}

export type ExecutorReadySuccessResponse = JsonRpcSuccessResponse<ExecutorReadyResult>;

export interface ExecutorHeartbeatParams {
  runId: string;
  executorId: string;
  sequence: number;
  clientTimestamp: string;
}

export type ExecutorHeartbeatNotification = JsonRpcNotification<ExecutorHeartbeatParams> & {
  params: ExecutorHeartbeatParams;
};

export interface ToolRpcExecuteArguments {
  [key: string]: unknown;
}

export interface ToolExecuteParams {
  commandId: string;
  runId: string;
  stepIndex: number;
  toolCallId: string;
  toolName: ToolRpcToolName | string;
  arguments: ToolRpcExecuteArguments;
  deadlineMs: number;
}

export type ToolRpcExecuteRequest = JsonRpcRequest<ToolExecuteParams> & { params: ToolExecuteParams };

export type ToolRpcProgressStream = 'stdout' | 'stderr';

export interface ToolProgressParams {
  commandId: string;
  runId: string;
  stepIndex: number;
  toolCallId: string;
  toolName: string;
  stream: ToolRpcProgressStream;
  sequence: number;
  delta: string;
}

export type ToolRpcProgressNotification = JsonRpcNotification<ToolProgressParams> & { params: ToolProgressParams };

export interface ToolCancelParams {
  runId: string;
  commandIds: string[];
  reason?: string;
}

export type ToolRpcCancelNotification = JsonRpcNotification<ToolCancelParams> & { params: ToolCancelParams };

export interface ToolRpcResultData {
  command?: string;
  filePath?: string;
  content?: string;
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

export type ToolRpcResultEnvelope = JsonRpcSuccessResponse<ToolRpcResultPayload>;

export interface ToolRpcErrorData extends ToolRpcResultData {
  commandId?: string;
  runId?: string;
  stepIndex?: number;
  toolCallId?: string;
  toolName?: string;
  errorCode?: string;
  summary?: string;
}

export type ToolRpcErrorEnvelope = JsonRpcErrorResponse<ToolRpcErrorData>;

export type ToolRpcFinalEnvelope = ToolRpcResultEnvelope | ToolRpcErrorEnvelope;

export type ToolRpcOutgoingMessage =
  | ExecutorReadyRequest
  | ExecutorHeartbeatNotification
  | ToolRpcProgressNotification
  | ToolRpcCancelNotification
  | ToolRpcResultEnvelope
  | ToolRpcErrorEnvelope;

export interface ToolRpcExecutionContext {
  onProgress: (notification: ToolRpcProgressNotification) => void;
  signal?: AbortSignal;
}

export interface ToolRpcExecutionResult {
  envelope: ToolRpcFinalEnvelope;
}

export type ToolRpcClientConnectionState = 'idle' | 'connecting' | 'connected' | 'reconnecting' | 'disconnected';

export type ToolRpcClientLifecycleEvent =
  | {
      type: 'preparing';
      runId: string;
      attempt: number;
    }
  | {
      type: 'ready_requested';
      runId: string;
      attempt: number;
    }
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

export type ToolRpcJsonRpcId = JsonRpcId;
