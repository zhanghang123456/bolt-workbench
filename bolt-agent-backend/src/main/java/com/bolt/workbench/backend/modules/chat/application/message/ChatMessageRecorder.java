package com.bolt.workbench.backend.modules.chat.application.message;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import java.util.Map;

/**
 * Chat message 记录器，负责从执行命令中提取本次请求的 user message。
 */
public interface ChatMessageRecorder {

    ChatMessageRecord recordUserMessage(ChatExecutionCommand command, ChatConversation conversation);

    ChatMessageRecord recordAssistantMessage(
            ChatExecutionCommand command,
            Long conversationId,
            Long runId,
            String assistantContent);

    ChatMessageRecord recordAssistantMessage(
            ChatExecutionCommand command,
            Long conversationId,
            Long runId,
            String assistantContent,
            Map<String, Object> metadata);
}
