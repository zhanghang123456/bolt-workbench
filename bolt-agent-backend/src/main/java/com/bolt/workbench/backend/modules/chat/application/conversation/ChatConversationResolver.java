package com.bolt.workbench.backend.modules.chat.application.conversation;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;

/**
 * 解析或创建 Chat conversation，屏蔽旧前端 conversationId 缺失场景。
 */
public interface ChatConversationResolver {

    ChatConversation resolve(ChatExecutionCommand command);
}
