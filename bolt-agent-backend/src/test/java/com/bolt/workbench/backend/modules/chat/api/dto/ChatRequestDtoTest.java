package com.bolt.workbench.backend.modules.chat.api.dto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatRequestDtoTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldDeserializeLegacyChatPayloadAndKeepUnknownFields() throws Exception {
        String payload = """
                {
                  "messages": [
                    {
                      "id": "msg-1",
                      "role": "user",
                      "content": [
                        {
                          "type": "text",
                          "text": "hello"
                        }
                      ],
                      "parts": [
                        {
                          "type": "tool-invocation",
                          "tool_invocation": {
                            "toolName": "write_file"
                          },
                          "partExtra": true
                        }
                      ],
                      "annotations": [
                        "hidden",
                        {
                          "type": "usage",
                          "totalTokens": 12
                        }
                      ],
                      "experimental_attachments": [
                        {
                          "name": "image.png"
                        }
                      ],
                      "messageExtra": "kept"
                    }
                  ],
                  "files": {
                    "src/App.tsx": {
                      "type": "file",
                      "content": "console.log('hi');",
                      "unknownFileFlag": true
                    }
                  },
                  "promptId": "starter",
                  "contextOptimization": true,
                  "chatMode": "build",
                  "designScheme": {
                    "value": "modern",
                    "theme": "sunrise"
                  },
                  "supabase": {
                    "isConnected": true,
                    "hasSelectedProject": false,
                    "credentials": {
                      "supabaseUrl": "https://demo.supabase.co",
                      "anonKey": "anon-key",
                      "serviceRoleKey": "should-stay-opaque"
                    }
                  },
                  "maxLLMSteps": 8,
                  "apiKeys": {
                    "OpenAI": "sk-test"
                  },
                  "topLevelUnknown": {
                    "value": 1
                  }
                }
                """;

        ChatRequestDto dto = objectMapper.readValue(payload, ChatRequestDto.class);

        assertNotNull(dto);
        assertEquals("starter", dto.getPromptId());
        assertTrue(Boolean.TRUE.equals(dto.getContextOptimization()));
        assertEquals("build", dto.getChatMode().getValue());
        assertEquals("modern", dto.getDesignScheme().getValue());
        assertTrue(dto.getDesignScheme().getExtra().containsKey("theme"));
        assertEquals(8, dto.getMaxLLMSteps());
        assertEquals("sk-test", dto.getApiKeys().get("OpenAI"));
        assertTrue(dto.getExtra().containsKey("topLevelUnknown"));

        ChatMessageDto message = dto.getMessages().get(0);
        assertEquals("user", message.getRole());
        assertInstanceOf(java.util.List.class, message.getContent());
        assertEquals("hidden", message.getAnnotations().get(0));
        assertEquals("kept", message.getExtra().get("messageExtra"));
        assertEquals("image.png", ((java.util.Map<?, ?>) message.getExperimentalAttachments().get(0)).get("name"));

        ChatMessagePartDto part = message.getParts().get(0);
        assertEquals("tool-invocation", part.getType());
        assertTrue(part.getToolInvocation() instanceof java.util.Map<?, ?>);
        assertEquals(Boolean.TRUE, part.getExtra().get("partExtra"));
    }

    @Test
    void shouldAcceptStructuredModelProviderAndRuntimeOptionsTogether() throws Exception {
        String payload = """
                {
                  "messages": [],
                  "model": "gpt-5-mini",
                  "provider": {
                    "name": "OpenAI",
                    "label": "OpenAI"
                  },
                  "runtimeOptions": {
                    "maxLLMSteps": 4,
                    "temperature": 0.2
                  },
                  "maxLLMSteps": 2
                }
                """;

        ChatRequestDto dto = objectMapper.readValue(payload, ChatRequestDto.class);

        assertEquals("gpt-5-mini", dto.getModel());
        assertInstanceOf(java.util.LinkedHashMap.class, dto.getProvider());
        assertEquals(4, dto.getRuntimeOptions().getMaxLlmSteps());
        assertEquals(2, dto.getMaxLLMSteps());
    }

    @Test
    void shouldKeepSupabaseCredentialsOpaqueDuringDeserialization() throws Exception {
        String payload = """
                {
                  "messages": [],
                  "supabase": {
                    "isConnected": true,
                    "hasSelectedProject": true,
                    "credentials": {
                      "supabaseUrl": "https://demo.supabase.co",
                      "anonKey": "anon-key",
                      "projectRef": "demo-project"
                    }
                  }
                }
                """;

        ChatRequestDto dto = objectMapper.readValue(payload, ChatRequestDto.class);

        assertNotNull(dto.getSupabase());
        assertEquals("https://demo.supabase.co", dto.getSupabase().getCredentials().getSupabaseUrl());
        assertEquals("anon-key", dto.getSupabase().getCredentials().getAnonKey());

        String serialized = objectMapper.writeValueAsString(dto);
        JsonNode root = objectMapper.readTree(serialized);
        assertTrue(root.path("supabase").path("credentials").path("projectRef").isMissingNode());
    }
}
