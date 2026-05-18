import type { Message } from 'ai';
import { useCallback, useState } from 'react';
import { EnhancedStreamingMessageParser } from '~/lib/runtime/enhanced-message-parser';
import { workbenchStore } from '~/lib/stores/workbench';
import { createScopedLogger } from '~/utils/logger';
import {
  hasStructuredFileExecuted,
  hasStructuredShellExecuted,
  hasStructuredStartExecuted,
} from '~/lib/runtime/project-action-execution-registry';
import type { ActionCallbackData } from '~/lib/runtime/message-parser';

const logger = createScopedLogger('useMessageParser');

/**
 * 判断某个 legacy parser 触发的 action 是否已被 structured projectAction
 * consumer 执行过。命中则返回 true，调用端跳过 addAction / runAction，
 * 保证同一 message 内 structured 与 legacy 不重复执行。
 *
 * 设计依据：docs/结构化项目动作协议任务包/02-兼容契约索引.md 第 6 节「执行优先级」。
 * legacy parser 的 artifactId / actionId 与 structured 事件不同名，所以跨管线去重
 * 依赖「业务签名」：file -> filePath，shell -> command，start -> command。
 */
function isStructurallyExecuted(data: ActionCallbackData): boolean {
  const action = data.action;

  if (action.type === 'file') {
    return hasStructuredFileExecuted(action.filePath);
  }

  if (action.type === 'shell') {
    return hasStructuredShellExecuted(action.content);
  }

  if (action.type === 'start') {
    return hasStructuredStartExecuted(action.content);
  }

  return false;
}

const messageParser = new EnhancedStreamingMessageParser({
  callbacks: {
    onArtifactOpen: (data) => {
      logger.trace('onArtifactOpen', data);

      workbenchStore.showWorkbench.set(true);
      workbenchStore.addArtifact(data);
    },
    onArtifactClose: (data) => {
      logger.trace('onArtifactClose');

      workbenchStore.updateArtifact(data, { closed: true });
    },
    onActionOpen: (data) => {
      logger.trace('onActionOpen', data.action);

      // structured projectAction 已接管该 action：legacy no-op，避免重复 add
      if (isStructurallyExecuted(data)) {
        logger.trace('skip legacy onActionOpen: structurally executed', data.action);

        return;
      }

      /*
       * File actions are streamed, so we add them immediately to show progress
       * Shell actions are complete when created by enhanced parser, so we wait for close
       */
      if (data.action.type === 'file') {
        workbenchStore.addAction(data);
      }
    },
    onActionClose: (data) => {
      logger.trace('onActionClose', data.action);

      if (isStructurallyExecuted(data)) {
        logger.trace('skip legacy onActionClose: structurally executed', data.action);

        return;
      }

      /*
       * Add non-file actions (shell, build, start, etc.) when they close
       * Enhanced parser creates complete shell actions, so they're ready to execute
       */
      if (data.action.type !== 'file') {
        workbenchStore.addAction(data);
      }

      workbenchStore.runAction(data);
    },
    onActionStream: (data) => {
      logger.trace('onActionStream', data.action);

      if (isStructurallyExecuted(data)) {
        logger.trace('skip legacy onActionStream: structurally executed', data.action);

        return;
      }

      workbenchStore.runAction(data, true);
    },
  },
});
const extractTextContent = (message: Message) =>
  Array.isArray(message.content)
    ? (message.content.find((item) => item.type === 'text')?.text as string) || ''
    : message.content;

export function useMessageParser() {
  const [parsedMessages, setParsedMessages] = useState<{ [key: number]: string }>({});

  const parseMessages = useCallback((messages: Message[], isLoading: boolean) => {
    let reset = false;

    if (import.meta.env.DEV && !isLoading) {
      reset = true;
      messageParser.reset();
    }

    for (const [index, message] of messages.entries()) {
      if (message.role === 'assistant' || message.role === 'user') {
        const newParsedContent = messageParser.parse(message.id, extractTextContent(message));
        setParsedMessages((prevParsed) => ({
          ...prevParsed,
          [index]: !reset ? (prevParsed[index] || '') + newParsedContent : newParsedContent,
        }));
      }
    }
  }, []);

  return { parsedMessages, parseMessages };
}
