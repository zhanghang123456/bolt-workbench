package com.bolt.workbench.backend.modules.llm.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class EnhancePromptRequestDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldDeserializeLegacyEnhancerPayload() throws Exception {
        String json = """
                {
                  "message": "Refine this prompt",
                  "model": "claude-3-5-sonnet",
                  "provider": {
                    "name": "Anthropic",
                    "label": "Anthropic"
                  },
                  "apiKeys": {
                    "Anthropic": "ak-test"
                  },
                  "modelSelection": {
                    "provider": "Anthropic",
                    "model": "claude-3-5-sonnet"
                  }
                }
                """;

        EnhancePromptRequestDto dto = objectMapper.readValue(json, EnhancePromptRequestDto.class);

        assertNotNull(dto);
        assertEquals("Refine this prompt", dto.getMessage());
        assertEquals("Anthropic", dto.getProvider().getName());
        assertEquals("ak-test", dto.getApiKeys().get("Anthropic"));
        assertEquals("claude-3-5-sonnet", dto.getModelSelection().getModel());
    }
}
