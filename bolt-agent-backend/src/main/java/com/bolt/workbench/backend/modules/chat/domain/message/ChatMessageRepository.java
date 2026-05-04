package com.bolt.workbench.backend.modules.chat.domain.message;

import java.util.List;
import java.util.Optional;

/**
 * Message 仓储边界，供后续持久化编排保存 user / assistant 消息。
 */
public interface ChatMessageRepository {

    ChatMessageRecord save(ChatMessageRecord messageRecord);

    ChatMessageRecord appendWithNextSequence(ChatMessageRecord messageRecord);

    Optional<ChatMessageRecord> findById(Long messageId);

    List<ChatMessageRecord> findRecentByConversationId(Long conversationId, int limit);

    List<ChatMessageRecord> findByConversationId(Long conversationId);

    long nextSequenceNo(Long conversationId);
}
