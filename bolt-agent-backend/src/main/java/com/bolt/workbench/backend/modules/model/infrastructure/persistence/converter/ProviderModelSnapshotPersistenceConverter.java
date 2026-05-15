package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderModelCachePo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Provider model snapshot 与 agent_provider_model_cache PO 的转换器，集中处理 models JSON。
 */
@Component
@RequiredArgsConstructor
public class ProviderModelSnapshotPersistenceConverter {

    private static final TypeReference<List<ModelInfo>> MODEL_LIST_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    /**
     * 将领域 snapshot 转为 PO，保证持久化层只写安全字段。
     */
    public AgentProviderModelCachePo toPo(ProviderModelSnapshot snapshot) {
        return AgentProviderModelCachePo.builder()
                .id(snapshot.getId())
                .provider(snapshot.getProvider())
                .cacheKey(snapshot.getCacheKey())
                .modelsJson(toModelsJson(snapshot.getModels()))
                .status(snapshot.getStatus() == null ? null : snapshot.getStatus().name())
                .credentialSource(snapshot.getCredentialSource() == null ? null : snapshot.getCredentialSource().name())
                .failureCode(snapshot.getFailureCode())
                .failureMessage(snapshot.getFailureMessage())
                .expiresAt(snapshot.getExpiresAt())
                .createdAt(snapshot.getCreatedAt())
                .updatedAt(snapshot.getUpdatedAt())
                .build();
    }

    /**
     * 将 PO 还原为领域 snapshot，供应用层安全兜底读取。
     */
    public ProviderModelSnapshot toSnapshot(AgentProviderModelCachePo po) {
        return ProviderModelSnapshot.builder()
                .id(po.getId())
                .provider(po.getProvider())
                .cacheKey(po.getCacheKey())
                .models(readModels(po.getModelsJson()))
                .status(parseEnum(po.getStatus(), ProviderModelSnapshotStatus.class))
                .credentialSource(parseEnum(po.getCredentialSource(), CredentialSource.class))
                .failureCode(po.getFailureCode())
                .failureMessage(po.getFailureMessage())
                .expiresAt(po.getExpiresAt())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private String toModelsJson(List<ModelInfo> models) {
        try {
            return objectMapper.writeValueAsString(models == null ? List.of() : models);
        } catch (JsonProcessingException exception) {
            throw new PersistenceInfrastructureException("Failed to serialize provider model snapshot", exception);
        }
    }

    private List<ModelInfo> readModels(String modelsJson) {
        if (modelsJson == null || modelsJson.isBlank()) {
            return List.of();
        }
        try {
            return List.copyOf(objectMapper.readValue(modelsJson, MODEL_LIST_TYPE));
        } catch (Exception exception) {
            throw new PersistenceInfrastructureException("Failed to deserialize provider model snapshot", exception);
        }
    }

    private <T extends Enum<T>> T parseEnum(String value, Class<T> type) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Enum.valueOf(type, value);
    }
}
