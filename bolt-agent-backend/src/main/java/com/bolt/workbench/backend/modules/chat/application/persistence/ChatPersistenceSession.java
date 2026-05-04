package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 一次 Chat begin 事务的持久化结果，供后续流式阶段复用。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatPersistenceSession {

    private ChatConversation conversation;
    private ChatMessageRecord userMessage;
    private ChatMessageRecord assistantMessage;
    private ChatRunRecord run;
}
