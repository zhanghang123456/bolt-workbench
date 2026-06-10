package com.bolt.workbench.backend.modules.model.api.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ProviderSettingDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldDeserializeLegacyOpenAiLikeModelsField() throws Exception {
        String payload = """
                {
                  "enabled": true,
                  "baseUrl": "http://localhost:11434",
                  "OPENAI_LIKE_API_MODELS": "gpt-4o-mini,claude-3.5-sonnet"
                }
                """;

        ProviderSettingDto dto = objectMapper.readValue(payload, ProviderSettingDto.class);

        assertTrue(Boolean.TRUE.equals(dto.getEnabled()));
        assertEquals("http://localhost:11434", dto.getBaseUrl());
        assertEquals("gpt-4o-mini,claude-3.5-sonnet", dto.getOpenAiLikeApiModels());
    }

    @Test
    void shouldSerializeUsingCamelCaseCompatibilityFieldName() throws Exception {
        ProviderSettingDto dto = new ProviderSettingDto(true, "http://localhost:11434", "gpt-4o-mini");

        String json = objectMapper.writeValueAsString(dto);
        JsonNode node = objectMapper.readTree(json);

        assertEquals("gpt-4o-mini", node.path("openAiLikeApiModels").asText());
    }
}
