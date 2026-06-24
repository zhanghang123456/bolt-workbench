package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversation;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentConversationPo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Conversation 领域对象与持久化对象转换器，集中处理 metadata_json 映射。
 */
@Component
public class ChatConversationPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;
    private final CredentialRedactor credentialRedactor;

    public ChatConversationPersistenceConverter(JsonColumnMapper jsonColumnMapper) {
        this(jsonColumnMapper, new CredentialRedactor());
    }

    @Autowired
    public ChatConversationPersistenceConverter(JsonColumnMapper jsonColumnMapper, CredentialRedactor credentialRedactor) {
        this.jsonColumnMapper = jsonColumnMapper;
        this.credentialRedactor = credentialRedactor;
    }

    public AgentConversationPo toPo(ChatConversation conversation) {
        return AgentConversationPo.builder()
                .id(conversation.getId())
                .userId(conversation.getUserId())
                .tenantId(conversation.getTenantId())
                .title(conversation.getTitle())
                .status(conversation.getStatus())
                .source(conversation.getSource())
                .workspaceId(conversation.getWorkspaceId())
                .createdAt(conversation.getCreatedAt())
                .updatedAt(conversation.getUpdatedAt())
                .archivedAt(conversation.getArchivedAt())
                .deletedAt(conversation.getDeletedAt())
                .metadataJson(jsonColumnMapper.toJson(credentialRedactor.sanitizeMap(conversation.getMetadata())))
                .build();
    }

    public ChatConversation toDomain(AgentConversationPo po) {
        return ChatConversation.builder()
                .id(po.getId())
                .userId(po.getUserId())
                .tenantId(po.getTenantId())
                .title(po.getTitle())
                .status(po.getStatus())
                .source(po.getSource())
                .workspaceId(po.getWorkspaceId())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .archivedAt(po.getArchivedAt())
                .deletedAt(po.getDeletedAt())
                .metadata(jsonColumnMapper.toMap(po.getMetadataJson()))
                .build();
    }
}
