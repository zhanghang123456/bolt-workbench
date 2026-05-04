package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;

/**
 * Chat 主流程进入 LLM 前的持久化编排边界。
 */
public interface ChatPersistenceOrchestrator {

    ChatPersistenceSession begin(ChatExecutionCommand command);
}
