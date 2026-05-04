package com.bolt.workbench.backend.infrastructure.persistence.json;

import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 统一 JSONB 列与业务对象的序列化/反序列化，避免重复手写 Jackson 细节。
 */
@Component
@RequiredArgsConstructor
public class JsonColumnMapper {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public String toJson(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to serialize json column", ex);
        }
    }

    public Map<String, Object> toMap(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to parse json column", ex);
        }
    }
}

