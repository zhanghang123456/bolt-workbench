import { workbenchStore } from '~/lib/stores/workbench';
import type { ActionCallbackData, ArtifactCallbackData } from '~/lib/runtime/message-parser';
import type { ProjectActionEffect } from '~/lib/runtime/project-action-event';
import {
  markStructuredFileExecuted,
  markStructuredShellExecuted,
  markStructuredStartExecuted,
} from '~/lib/runtime/project-action-execution-registry';
import { createScopedLogger } from '~/utils/logger';

const logger = createScopedLogger('projectActionEffects');

/**
 * 将 ProjectAction 聚合结果路由到 workbenchStore，供 legacy data part 与 typed SSE v2 共用。
 */
export function applyProjectActionEffect(effect: ProjectActionEffect): void {
  try {
    switch (effect.kind) {
      case 'artifactOpen': {
        workbenchStore.showWorkbench.set(true);

        const data: ArtifactCallbackData = {
          messageId: effect.runId,
          id: effect.artifactId,
          artifactId: effect.artifactId,
          title: effect.title,
        };
        workbenchStore.addArtifact(data);
        break;
      }
      case 'artifactClose': {
        const data: ArtifactCallbackData = {
          messageId: effect.runId,
          id: effect.artifactId,
          artifactId: effect.artifactId,
          title: '',
        };
        workbenchStore.updateArtifact(data, { closed: true });
        break;
      }
      case 'fileOpen': {
        const data: ActionCallbackData = {
          messageId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          action: { type: 'file', filePath: effect.filePath, content: '' },
        };
        workbenchStore.addAction(data);

        // v2 顺序状态机中，active file 在 open 时进入 running；pending file 只登记不执行。
        if (effect.status === 'running') {
          workbenchStore.runAction(data, true);
        }
        break;
      }
      case 'fileStream': {
        const data: ActionCallbackData = {
          messageId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          action: { type: 'file', filePath: effect.filePath, content: effect.content },
        };
        workbenchStore.runAction(data, true);
        break;
      }
      case 'fileClose': {
        const data: ActionCallbackData = {
          messageId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          action: { type: 'file', filePath: effect.filePath, content: effect.content },
        };
        workbenchStore.runAction(data);
        markStructuredFileExecuted(effect.filePath);
        break;
      }
      case 'shellAction': {
        const data: ActionCallbackData = {
          messageId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          action: { type: 'shell', content: effect.command },
        };

        // 当前阶段 shell action 不走审批流，收到后直接进入现有 ActionRunner 执行链路。
        workbenchStore.addAction(data);
        workbenchStore.runAction(data);
        markStructuredShellExecuted(effect.command);
        break;
      }
      case 'startAction': {
        const data: ActionCallbackData = {
          messageId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          action: { type: 'start', content: effect.command },
        };
        workbenchStore.addAction(data);
        markStructuredStartExecuted(effect.command);
        break;
      }
      case 'actionError': {
        logger.warn('projectAction action.error received', {
          runId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          code: effect.code,
          message: effect.message,
        });
        break;
      }
      default: {
        const _exhaustive: never = effect;

        return _exhaustive;
      }
    }
  } catch (err) {
    logger.warn('projectAction effect apply failed', {
      kind: effect.kind,
      error: err instanceof Error ? err.message : String(err),
    });
  }
}

export function failProjectActionsForRun(runId: string | undefined, message?: string): void {
  if (!runId) {
    return;
  }

  // run.failed 是 typed SSE v2 的终态信号，需收口仍在等待/执行中的结构化动作。
  workbenchStore.failActionsForRun(runId, message);
}
