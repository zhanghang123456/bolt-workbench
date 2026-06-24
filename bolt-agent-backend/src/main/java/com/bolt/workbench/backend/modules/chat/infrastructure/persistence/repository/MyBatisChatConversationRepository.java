package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationRepository;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationStatus;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatConversationPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentConversationPo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentConversationMapper;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * MyBatis-Flex Conversation 仓储实现，封装 Mapper 与 PO 细节。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisChatConversationRepository implements ChatConversationRepository {

    private final AgentConversationMapper conversationMapper;
    private final ChatConversationPersistenceConverter converter;
    private final IdGenerator idGenerator;

    @Override
    public ChatConversation create(ChatConversation conversation) {
        try {
            OffsetDateTime now = conversation.getCreatedAt() == null ? OffsetDateTime.now() : conversation.getCreatedAt();
            ChatConversation conversationToPersist = ChatConversation.builder()
                    .id(conversation.getId() == null ? idGenerator.nextId() : conversation.getId())
                    .userId(conversation.getUserId())
                    .tenantId(conversation.getTenantId())
                    .title(conversation.getTitle())
                    .status(conversation.getStatus() == null ? ChatConversationStatus.ACTIVE.name() : conversation.getStatus())
                    .source(conversation.getSource())
                    .workspaceId(conversation.getWorkspaceId())
                    .createdAt(now)
                    .updatedAt(conversation.getUpdatedAt() == null ? now : conversation.getUpdatedAt())
                    .archivedAt(conversation.getArchivedAt())
                    .deletedAt(conversation.getDeletedAt())
                    .metadata(conversation.getMetadata())
                    .build();
            AgentConversationPo po = converter.toPo(conversationToPersist);
            conversationMapper.insert(po);
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create chat conversation", ex);
        }
    }

    @Override
    public Optional<ChatConversation> findById(Long conversationId) {
        try {
            AgentConversationPo po = conversationMapper.selectOneById(conversationId);
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load chat conversation", ex);
        }
    }

    @Override
    public void bindWorkspace(Long conversationId, Long workspaceId, OffsetDateTime updatedAt) {
        mutate(conversationId, po -> {
            po.setWorkspaceId(workspaceId);
            po.setUpdatedAt(updatedAt);
        }, "Failed to bind workspace to chat conversation");
    }

    @Override
    public void touch(Long conversationId, OffsetDateTime updatedAt) {
        mutate(conversationId, po -> po.setUpdatedAt(updatedAt), "Failed to touch chat conversation");
    }

    @Override
    public void archive(Long conversationId, OffsetDateTime archivedAt) {
        mutate(conversationId, po -> {
            po.setStatus(ChatConversationStatus.ARCHIVED.name());
            po.setArchivedAt(archivedAt);
            po.setUpdatedAt(archivedAt);
        }, "Failed to archive chat conversation");
    }

    @Override
    public void softDelete(Long conversationId, OffsetDateTime deletedAt) {
        mutate(conversationId, po -> {
            po.setStatus(ChatConversationStatus.DELETED.name());
            po.setDeletedAt(deletedAt);
            po.setUpdatedAt(deletedAt);
        }, "Failed to delete chat conversation");
    }

    private void mutate(Long conversationId, ConversationMutation mutation, String failureMessage) {
        try {
            AgentConversationPo po = conversationMapper.selectOneById(conversationId);
            if (po == null) {
                throw new PersistenceInfrastructureException("Chat conversation not found: " + conversationId, null);
            }
            mutation.apply(po);
            conversationMapper.update(po);
        } catch (PersistenceInfrastructureException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException(failureMessage, ex);
        }
    }

    @FunctionalInterface
    private interface ConversationMutation {
        void apply(AgentConversationPo po);
    }
}
