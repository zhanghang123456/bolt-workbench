import { WORK_DIR } from '~/utils/constants';
import { createScopedLogger } from '~/utils/logger';
import { webcontainer, webcontainerContext } from '~/lib/webcontainer';
import { workbenchStore } from '~/lib/stores/workbench';
import { AutoSaveError } from './types';
import { createCommandOutputTail } from './command-output';
import {
  createToolRpcErrorEnvelope,
  createToolRpcProgressNotification,
  createToolRpcResultEnvelope,
} from './codec';
import { saveAllFilesWithChecks } from './unsaved-file-auto-saver';
import { workspaceFsMutex } from './workspace-fs-mutex';
import { resolveFileActionPath } from '../action-runner';
import type {
  ToolRpcExecuteRequest,
  ToolRpcExecutionContext,
  ToolRpcExecutionResult,
  ToolRpcResultData,
  ToolRpcToolName,
} from './protocol';

const logger = createScopedLogger('WebContainerExecutor');

const ERROR_CODE_UNKNOWN_TOOL = 'UNKNOWN_TOOL';
const ERROR_CODE_INVALID_ARGUMENTS = 'INVALID_ARGUMENTS';
const ERROR_CODE_COMMAND_SPAWN_FAILED = 'COMMAND_SPAWN_FAILED';
const ERROR_CODE_COMMAND_EXIT_NONZERO = 'COMMAND_EXIT_NONZERO';
const ERROR_CODE_AUTO_SAVE_FAILED = 'AUTO_SAVE_FAILED';

function isString(value: unknown): value is string {
  return typeof value === 'string';
}

function isAbortError(error: unknown): boolean {
  return error instanceof Error && error.name === 'AbortError';
}

async function sha256Hex(contentBytes: Uint8Array): Promise<string> {
  const digest = await globalThis.crypto.subtle.digest('SHA-256', contentBytes);
  const digestBytes = new Uint8Array(digest);

  return Array.from(digestBytes, (byte) => byte.toString(16).padStart(2, '0')).join('');
}

function buildAutoSaveErrorEnvelope(
  request: ToolRpcExecuteRequest,
  error: AutoSaveError,
): ToolRpcExecutionResult {
  return {
    envelope: createToolRpcErrorEnvelope({
      id: request.id,
      code: -32022,
      message: 'Auto save failed before tool execution',
      data: {
        commandId: request.params.commandId,
        runId: request.params.runId,
        stepIndex: request.params.stepIndex,
        toolCallId: request.params.toolCallId,
        toolName: request.params.toolName,
        errorCode: ERROR_CODE_AUTO_SAVE_FAILED,
        failedFiles: error.details.failedFiles,
        reason: error.details.reason,
      },
    }),
  };
}

function buildInvalidArgumentsEnvelope(request: ToolRpcExecuteRequest, reason: string): ToolRpcExecutionResult {
  return {
    envelope: createToolRpcErrorEnvelope({
      id: request.id,
      code: -32602,
      message: reason,
      data: {
        commandId: request.params.commandId,
        runId: request.params.runId,
        stepIndex: request.params.stepIndex,
        toolCallId: request.params.toolCallId,
        toolName: request.params.toolName,
        errorCode: ERROR_CODE_INVALID_ARGUMENTS,
      },
    }),
  };
}

function buildUnknownToolEnvelope(request: ToolRpcExecuteRequest): ToolRpcExecutionResult {
  return {
    envelope: createToolRpcErrorEnvelope({
      id: request.id,
      code: -32001,
      message: `Unknown tool: ${request.params.toolName}`,
      data: {
        commandId: request.params.commandId,
        runId: request.params.runId,
        stepIndex: request.params.stepIndex,
        toolCallId: request.params.toolCallId,
        toolName: request.params.toolName,
        errorCode: ERROR_CODE_UNKNOWN_TOOL,
      },
    }),
  };
}

export class WebContainerExecutor {
  async whenReady(): Promise<void> {
    if (!webcontainerContext.loaded) {
      throw new Error('WebContainer is not ready');
    }

    await workbenchStore.ensureBoltTerminalReady();
  }

  abortAll(): void {
    this.#abortActiveShellCommand();
    workbenchStore.abortAllActions();
  }

  async execute(request: ToolRpcExecuteRequest, context: ToolRpcExecutionContext): Promise<ToolRpcExecutionResult> {
    const toolName = request.params.toolName as ToolRpcToolName;
    this.#throwIfAborted(context.signal);

    try {
      await saveAllFilesWithChecks({ reason: 'before-tool' });
    } catch (error) {
      if (error instanceof AutoSaveError) {
        return buildAutoSaveErrorEnvelope(request, error);
      }
      throw error;
    }

    this.#throwIfAborted(context.signal);

    switch (toolName) {
      case 'project_write_file':
        return this.#executeWriteFile(request, context.signal);
      case 'project_read_file':
        return this.#executeReadFile(request, context.signal);
      case 'project_run_command':
        return this.#executeRunCommand(request, context);
      default:
        return buildUnknownToolEnvelope(request);
    }
  }

  async #executeWriteFile(request: ToolRpcExecuteRequest, signal?: AbortSignal): Promise<ToolRpcExecutionResult> {
    this.#throwIfAborted(signal);
    const { arguments: args } = request.params;
    const filePath = args.filePath;
    const content = args.content;

    if (!isString(filePath) || !isString(content)) {
      return buildInvalidArgumentsEnvelope(request, 'project_write_file requires filePath:string and content:string');
    }

    const fullPath = await workspaceFsMutex.runExclusive(async () => {
      return workbenchStore.writeFileFromTool(filePath, content);
    });
    this.#throwIfAborted(signal);

    const contentBytes = new TextEncoder().encode(content);
    const bytes = contentBytes.length;
    const lines = content.length === 0 ? 0 : content.split(/\r?\n/).length;
    const sha256 = await sha256Hex(contentBytes);

    return {
      envelope: createToolRpcResultEnvelope(request.id, {
        commandId: request.params.commandId,
        runId: request.params.runId,
        stepIndex: request.params.stepIndex,
        toolCallId: request.params.toolCallId,
        toolName: request.params.toolName,
        status: 'success',
        summary: 'File written successfully',
        data: {
          filePath: fullPath.startsWith(`${WORK_DIR}/`) ? fullPath.slice(WORK_DIR.length + 1) : filePath,
          bytes,
          lines,
          sha256,
        },
      }),
    };
  }

  async #executeReadFile(request: ToolRpcExecuteRequest, signal?: AbortSignal): Promise<ToolRpcExecutionResult> {
    this.#throwIfAborted(signal);
    const filePath = request.params.arguments.filePath;

    if (!isString(filePath)) {
      return buildInvalidArgumentsEnvelope(request, 'project_read_file requires filePath:string');
    }

    await this.whenReady();
    const wc = await webcontainer;
    const { relativePath } = resolveFileActionPath(wc.workdir, filePath);
    const rawContent = await wc.fs.readFile(relativePath, 'utf-8');
    this.#throwIfAborted(signal);
    const content = typeof rawContent === 'string' ? rawContent : new TextDecoder().decode(rawContent);
    const contentBytes = new TextEncoder().encode(content);

    return {
      envelope: createToolRpcResultEnvelope(request.id, {
        commandId: request.params.commandId,
        runId: request.params.runId,
        stepIndex: request.params.stepIndex,
        toolCallId: request.params.toolCallId,
        toolName: request.params.toolName,
        status: 'success',
        summary: 'File read successfully',
        data: {
          filePath: relativePath,
          content,
          bytes: contentBytes.length,
          lines: content.length === 0 ? 0 : content.split(/\r?\n/).length,
          sha256: await sha256Hex(contentBytes),
        },
      }),
    };
  }

  async #executeRunCommand(
    request: ToolRpcExecuteRequest,
    context: ToolRpcExecutionContext,
  ): Promise<ToolRpcExecutionResult> {
    this.#throwIfAborted(context.signal);
    const command = request.params.arguments.command;

    if (!isString(command)) {
      return buildInvalidArgumentsEnvelope(request, 'project_run_command requires command:string');
    }

    await this.whenReady();
    const shell = workbenchStore.boltTerminal;
    const abortShellCommand = () => {
      this.#abortActiveShellCommand(request.params.commandId);
    };
    context.signal?.addEventListener('abort', abortShellCommand, { once: true });

    try {
      const start = Date.now();
      const result = await shell.executeCommand(request.params.commandId, command, () => {
        context.signal?.throwIfAborted?.();
      });

      const outputTail = createCommandOutputTail(result?.output);
      const stdoutTail = outputTail.text ?? '';
      const stderrTail = '';
      const durationMs = Date.now() - start;
      let lastProgressOutput = '';

      if (stdoutTail) {
        lastProgressOutput = stdoutTail;
        context.onProgress(
          createToolRpcProgressNotification({
            commandId: request.params.commandId,
            runId: request.params.runId,
            stepIndex: request.params.stepIndex,
            toolCallId: request.params.toolCallId,
            toolName: request.params.toolName,
            stream: 'stdout',
            sequence: 1,
            delta: stdoutTail,
          }),
        );
      }

      const data: ToolRpcResultData = {
        command,
        stdoutTail: lastProgressOutput || stdoutTail,
        stderrTail,
        exitCode: result?.exitCode ?? 0,
        durationMs,
        effectiveCwd: WORK_DIR,
      };

      if ((result?.exitCode ?? 0) !== 0) {
        return {
          envelope: createToolRpcErrorEnvelope({
            id: request.id,
            code: -32010,
            message: 'Command exited with non-zero code',
            data: {
              commandId: request.params.commandId,
              runId: request.params.runId,
              stepIndex: request.params.stepIndex,
              toolCallId: request.params.toolCallId,
              toolName: request.params.toolName,
              errorCode: ERROR_CODE_COMMAND_EXIT_NONZERO,
              command,
              stdoutTail,
              stderrTail,
              exitCode: result?.exitCode ?? 0,
              durationMs,
            },
          }),
        };
      }

      return {
        envelope: createToolRpcResultEnvelope(request.id, {
          commandId: request.params.commandId,
          runId: request.params.runId,
          stepIndex: request.params.stepIndex,
          toolCallId: request.params.toolCallId,
          toolName: request.params.toolName,
          status: 'success',
          summary: `Command exited with code ${String(result?.exitCode ?? 0)}`,
          data,
        }),
      };
    } catch (error) {
      if (isAbortError(error)) {
        throw error;
      }
      logger.error('Tool RPC command execution failed', error);

      return {
        envelope: createToolRpcErrorEnvelope({
          id: request.id,
          code: -32011,
          message: 'Command process failed to start',
          data: {
            commandId: request.params.commandId,
            runId: request.params.runId,
            stepIndex: request.params.stepIndex,
            toolCallId: request.params.toolCallId,
            toolName: request.params.toolName,
            errorCode: ERROR_CODE_COMMAND_SPAWN_FAILED,
            command,
          },
        }),
      };
    } finally {
      context.signal?.removeEventListener('abort', abortShellCommand);
    }
  }

  #throwIfAborted(signal?: AbortSignal): void {
    signal?.throwIfAborted?.();

    if (signal?.aborted) {
      throw signal.reason instanceof Error ? signal.reason : new DOMException('The operation was aborted', 'AbortError');
    }
  }

  #abortActiveShellCommand(commandId?: string): void {
    const shell = workbenchStore.boltTerminal;
    const executionState = shell.executionState.get();

    if (!executionState?.active) {
      return;
    }

    if (commandId && executionState.sessionId !== commandId) {
      return;
    }

    try {
      executionState.abort?.();
    } catch (error) {
      if (!isAbortError(error)) {
        logger.warn('Failed to abort active Tool RPC command', error);
      }
    }

    shell.terminal?.input('\x03');
  }
}
