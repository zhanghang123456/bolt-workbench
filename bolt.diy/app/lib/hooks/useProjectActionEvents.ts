import { useEffect, useRef } from 'react';
import type { JSONValue } from 'ai';
import {
  ProjectActionAggregator,
  isProjectActionEvent,
} from '~/lib/runtime/project-action-event';
import { resetStructuredActionRegistry } from '~/lib/runtime/project-action-execution-registry';
import { applyProjectActionEffect } from '~/lib/hooks/project-action-effects';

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
