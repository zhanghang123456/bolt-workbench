package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.model.domain.ProviderConfigRecord;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderConfigPo;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ProviderConfig 的领域对象与 PO 转换器。
 */
@Component
@RequiredArgsConstructor
public class ProviderConfigPersistenceConverter {

    private static final Set<String> SENSITIVE_METADATA_KEYS = Set.of(
            "apikey", "api_key", "token", "secret", "credential", "password");

    private final JsonColumnMapper jsonColumnMapper;

    public AgentProviderConfigPo toPo(ProviderConfigRecord record) {
        return AgentProviderConfigPo.builder()
                .id(record.getId())
                .provider(record.getProvider())
                .baseUrl(record.getBaseUrl())
                .enabled(record.getEnabled())
                .source(record.getSource())
                .createdAt(record.getCreatedAt())
                .updatedAt(record.getUpdatedAt())
                .metadataJson(jsonColumnMapper.toJson(sanitizeMetadata(record.getMetadata())))
                .build();
    }

    public ProviderConfigRecord toRecord(AgentProviderConfigPo po) {
        return ProviderConfigRecord.builder()
                .id(po.getId())
                .provider(po.getProvider())
                .baseUrl(po.getBaseUrl())
                .enabled(po.getEnabled())
                .source(po.getSource())
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .metadata(jsonColumnMapper.toMap(po.getMetadataJson()))
                .build();
    }

    /**
     * 过滤常见敏感键，避免 ProviderConfig 骨架误写入密钥明文。
     */
    private Map<String, Object> sanitizeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : metadata.entrySet()) {
            String normalizedKey = entry.getKey() == null ? "" : entry.getKey().toLowerCase();
            if (SENSITIVE_METADATA_KEYS.stream().anyMatch(normalizedKey::contains)) {
                continue;
            }
            sanitized.put(entry.getKey(), entry.getValue());
        }
        return sanitized;
    }
}
