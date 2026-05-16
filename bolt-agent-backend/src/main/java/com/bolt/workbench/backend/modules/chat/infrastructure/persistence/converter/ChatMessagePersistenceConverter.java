package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageRecord;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentMessagePo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Message 领域对象与持久化对象转换器，集中处理 content_json / metadata_json。
 */
@Component
public class ChatMessagePersistenceConverter {

    private static final TypeReference<List<Map<String, Object>>> CONTENT_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;
    private final CredentialRedactor credentialRedactor;

    public ChatMessagePersistenceConverter(ObjectMapper objectMapper) {
        this(objectMapper, new CredentialRedactor());
    }

    @Autowired
    public ChatMessagePersistenceConverter(ObjectMapper objectMapper, CredentialRedactor credentialRedactor) {
        this.objectMapper = objectMapper;
        this.credentialRedactor = credentialRedactor;
    }

    public AgentMessagePo toPo(ChatMessageRecord record) {
        return AgentMessagePo.builder()
                .id(record.getId())
                .conversationId(record.getConversationId())
                .runId(record.getRunId())
                .role(record.getRole())
                .contentText(record.getContentText())
                .contentJson(toContentJson(record.getContentJson()))
                .provider(record.getProvider())
                .model(record.getModel())
                .sequenceNo(record.getSequenceNo())
                .createdAt(record.getCreatedAt())
                .metadataJson(toMapJson(credentialRedactor.sanitizeMap(record.getMetadata())))
                .build();
    }

    public ChatMessageRecord toDomain(AgentMessagePo po) {
        return ChatMessageRecord.builder()
                .id(po.getId())
                .conversationId(po.getConversationId())
                .runId(po.getRunId())
                .role(po.getRole())
                .contentText(po.getContentText())
                .contentJson(toContentList(po.getContentJson()))
                .provider(po.getProvider())
                .model(po.getModel())
                .sequenceNo(po.getSequenceNo())
                .createdAt(po.getCreatedAt())
                .metadata(toMap(po.getMetadataJson()))
                .build();
    }

    public List<Map<String, Object>> defaultTextContent(String contentText) {
        return List.of(Map.of("type", "text", "text", contentText == null ? "" : contentText));
    }

    private String toContentJson(List<Map<String, Object>> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to serialize message content json", ex);
        }
    }

    private String toMapJson(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to serialize message metadata json", ex);
        }
    }

    private List<Map<String, Object>> toContentList(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        try {
            return objectMapper.readValue(raw, CONTENT_TYPE);
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to parse message content json", ex);
        }
    }

    private Map<String, Object> toMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to parse message metadata json", ex);
        }
    }
}
