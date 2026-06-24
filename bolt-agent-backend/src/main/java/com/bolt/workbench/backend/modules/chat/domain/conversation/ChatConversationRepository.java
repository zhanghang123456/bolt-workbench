package com.bolt.workbench.backend.modules.chat.domain.conversation;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * Conversation 仓储边界，应用层只能依赖该领域接口。
 */
public interface ChatConversationRepository {

    ChatConversation create(ChatConversation conversation);

    Optional<ChatConversation> findById(Long conversationId);

    void bindWorkspace(Long conversationId, Long workspaceId, OffsetDateTime updatedAt);

    void touch(Long conversationId, OffsetDateTime updatedAt);

    void archive(Long conversationId, OffsetDateTime archivedAt);

    void softDelete(Long conversationId, OffsetDateTime deletedAt);
}
