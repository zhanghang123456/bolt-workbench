import { useEffect, useRef } from 'react';
import type { BoltChatStreamEvent } from '~/lib/runtime/bolt-chat-stream';
import { ProjectActionV2Aggregator } from '~/lib/runtime/project-action-event-v2';
import { resetStructuredActionRegistry } from '~/lib/runtime/project-action-execution-registry';
import { applyProjectActionEffect, failProjectActionsForRun } from '~/lib/hooks/project-action-effects';
import type { ProjectActionEffect } from '~/lib/runtime/project-action-event';

export interface UseProjectActionEventsV2Options {
  onArtifactOpened?: (effect: Extract<ProjectActionEffect, { kind: 'artifactOpen' }>) => void;
  onEffect?: (effect: ProjectActionEffect) => void;
}

export function useProjectActionEventsV2(
  events: BoltChatStreamEvent[] | undefined,
  options: UseProjectActionEventsV2Options = {},
): void {
  const { onArtifactOpened, onEffect } = options;
  const aggregatorRef = useRef<ProjectActionV2Aggregator | null>(null);
  const processedIndexRef = useRef(0);

  if (aggregatorRef.current === null) {
    aggregatorRef.current = new ProjectActionV2Aggregator();
  }

  useEffect(() => {
    const aggregator = aggregatorRef.current!;

    if (!events || events.length === 0) {
      aggregator.reset();
      resetStructuredActionRegistry();
      processedIndexRef.current = 0;
      return;
    }

    if (events.length < processedIndexRef.current) {
      // 外部替换/截断 events 时重新对齐，避免索引越界后漏消费新一轮 project.action。
      aggregator.reset();
      resetStructuredActionRegistry();
      processedIndexRef.current = 0;
    }

    const nextEvents = events.slice(processedIndexRef.current);
    processedIndexRef.current = events.length;

    for (const event of nextEvents) {
      if (event.event === 'run.failed') {
        const data = event.data as { runId?: string; message?: string };
        failProjectActionsForRun(data.runId, data.message);
        continue;
      }

      const effects = aggregator.consume(event);

      for (const effect of effects) {
        applyProjectActionEffect(effect);
        onEffect?.(effect);

        // artifact.opened 同时驱动聊天区 placeholder，workbench 副作用仍保持在 applyProjectActionEffect 内。
        if (effect.kind === 'artifactOpen') {
          onArtifactOpened?.(effect);
        }
      }
    }
  }, [events, onArtifactOpened, onEffect]);
}
