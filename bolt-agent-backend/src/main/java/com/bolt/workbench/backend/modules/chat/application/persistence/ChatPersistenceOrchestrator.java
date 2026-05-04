package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;

/**
 * Chat 主流程进入 LLM 前的持久化编排边界。
 */
public interface ChatPersistenceOrchestrator {

    ChatPersistenceSession begin(ChatExecutionCommand command);

    ChatPersistenceSession complete(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String assistantContent);

    ChatPersistenceSession fail(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Throwable error,
            String assistantContent);

    ChatPersistenceSession cancel(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String assistantContent);

    ChatPersistenceSession timeout(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Throwable error,
            String assistantContent);
}
