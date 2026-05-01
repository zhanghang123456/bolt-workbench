package com.bolt.workbench.backend.modules.llm.api.dto;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class LlmCallRequestDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldDeserializeLegacyLlmCallPayload() throws Exception {
        String json = """
                {
                  "system": "You are a helper",
                  "message": "Write a haiku",
                  "model": "gpt-4o-mini",
                  "provider": {
                    "name": "OpenAI",
                    "label": "OpenAI",
                    "icon": "openai",
                    "staticModels": []
                  },
                  "apiKeys": {
                    "OpenAI": "sk-test"
                  },
                  "metadata": {
                    "traceId": "trace-1"
                  },
                  "options": {
                    "temperature": 0.3,
                    "maxTokens": 256
                  }
                }
                """;

        LlmCallRequestDto dto = objectMapper.readValue(json, LlmCallRequestDto.class);

        assertNotNull(dto);
        assertEquals("You are a helper", dto.getSystem());
        assertEquals("Write a haiku", dto.getMessage());
        assertEquals("gpt-4o-mini", dto.getModel());
        assertEquals("OpenAI", dto.getProvider().getName());
        assertEquals("sk-test", dto.getApiKeys().get("OpenAI"));
        assertNull(dto.getStreamOutput());
    }
}
