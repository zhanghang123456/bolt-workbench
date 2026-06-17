export interface ToolRpcCommandPreview {
  exitCode?: number;
  stdoutTail?: string;
  stderrTail?: string;
  truncated: boolean;
}

export interface ToolRpcExecutionEvent {
  runId: string;
  stepIndex: number;
  commandId: string;
  toolCallId: string;
  toolName: string;
  status: 'pending' | 'running' | 'complete' | 'failed' | 'aborted';
  filePath?: string;
  command?: string;
  byteLength?: number;
  sha256?: string;
  error?: string;
  commandPreview?: ToolRpcCommandPreview;
}
