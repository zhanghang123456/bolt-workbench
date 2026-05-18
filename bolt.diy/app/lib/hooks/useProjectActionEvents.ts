import { useEffect, useRef } from 'react';
import type { JSONValue } from 'ai';
import { workbenchStore } from '~/lib/stores/workbench';
import { createScopedLogger } from '~/utils/logger';
import type { ActionCallbackData, ArtifactCallbackData } from '~/lib/runtime/message-parser';
import {
  ProjectActionAggregator,
  isProjectActionEvent,
  type ProjectActionEffect,
} from '~/lib/runtime/project-action-event';
import {
  markStructuredFileExecuted,
  markStructuredShellExecuted,
  markStructuredStartExecuted,
  resetStructuredActionRegistry,
} from '~/lib/runtime/project-action-execution-registry';

const logger = createScopedLogger('useProjectActionEvents');

/**
 * 消费 `useChat.data: JSONValue[]`（Chat.client.tsx 中别名为 `chatData`）中
 * `type === 'projectAction'` 且 `version === 1` 的 data part，通过
 * {@link ProjectActionAggregator} 聚合 file.open / file.delta / file.close，
 * 复用现有 `workbenchStore.addArtifact` / `updateArtifact` / `addAction` / `runAction`
 * API 写文件或登记命令。
 *
 * 去重与 fallback 边界：
 *  - 聚合器内部使用 `runId+artifactId+actionId+sequence` 去重，chatData 重放 / 乱序
 *    不会重复触发副作用（契约 02-兼容契约索引.md 第 6 节）。
 *  - structured 已执行的 file / shell / start 会被登记到
 *    project-action-execution-registry，legacy `useMessageParser` 会读取并
 *    在同一 message 内跳过对同一 action 的 add / run，避免重复执行。
 *  - 未命中 `type/version` 的 data part（如 progress）原样跳过，由各自已有管线处理；
 *    从不整体替换或清理 `chatData`（契约禁止）。
 *  - chatData 为 `undefined` / `[]`（onFinish / onError 中 setData(undefined|[])）时，
 *    重置聚合状态与 registry，避免跨 run 残留。
 *  - 本期严格禁止在前端做路径 / 字节 / 高风险命令 ad-hoc 校验（交于 T04）。
 */
export function useProjectActionEvents(chatData: JSONValue[] | undefined): void {
  const aggregatorRef = useRef<ProjectActionAggregator | null>(null);

  if (aggregatorRef.current === null) {
    aggregatorRef.current = new ProjectActionAggregator();
  }

  useEffect(() => {
    const aggregator = aggregatorRef.current!;

    if (!chatData || chatData.length === 0) {
      aggregator.reset();
      resetStructuredActionRegistry();

      return;
    }

    for (const entry of chatData) {
      if (!isProjectActionEvent(entry)) {
        // 其它 data part（如 progress）不拦截，交由各自的管线消费
        continue;
      }

      const effects = aggregator.consume(entry);

      for (const effect of effects) {
        applyProjectActionEffect(effect);
      }
    }
  }, [chatData]);
}

/**
 * 将聚合器输出的 effect 路由到 workbenchStore。仅依赖契约允许的现有 API，
 * 不新增任何公开字段。所有异常被吞掉并记日志，避免单条事件崩溃面板。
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
        // 契约：不能绕过现有确认策略。这里仅 addAction 登记动作；
        // requiresApproval=false 时按现有 ActionRunner / UI 策略才会实际调 runAction，
        // 这里不主动放宽。
        const data: ActionCallbackData = {
          messageId: effect.runId,
          artifactId: effect.artifactId,
          actionId: effect.actionId,
          action: { type: 'shell', content: effect.command },
        };
        workbenchStore.addAction(data);
        markStructuredShellExecuted(effect.command);
        break;
      }
      case 'startAction': {
        // start.action 是否自动执行交由现有前端策略决定。
        // 仅登记为 start 类型的 BoltAction，不主动 runAction。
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
        // 兑现“返回错误事件”契约：单个 action 降级 / 被拒，不崩面板。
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
        // 类型守门：未来新增 effect kind 时会在 TS 阶段警告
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
