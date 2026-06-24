package com.bolt.workbench.backend.modules.chat.application.persistence;

import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 保存 Chat begin 阶段产出的持久化对象。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatPersistenceSession {

    private ChatConversation conversation;
    private Long currentRevision;
    private ChatMessageRecord userMessage;
    private ChatMessageRecord assistantMessage;
    private ChatRunRecord run;
}
