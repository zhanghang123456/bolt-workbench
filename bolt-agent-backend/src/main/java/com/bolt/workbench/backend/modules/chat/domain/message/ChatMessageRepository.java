package com.bolt.workbench.backend.modules.chat.domain.message;

import java.util.List;
import java.util.Optional;

/**
 * 定义聊天消息的持久化接口。
 */
public interface ChatMessageRepository {

    ChatMessageRecord save(ChatMessageRecord messageRecord);

    ChatMessageRecord appendWithNextSequence(ChatMessageRecord messageRecord);

    Optional<ChatMessageRecord> findById(Long messageId);

    List<ChatMessageRecord> findRecentByConversationId(Long conversationId, int limit);

    List<ChatMessageRecord> findByConversationId(Long conversationId);

    long nextSequenceNo(Long conversationId);
}
