package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.chat.response.ChatResponseMetadata;
import dev.langchain4j.model.output.FinishReason;
import dev.langchain4j.model.output.TokenUsage;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class LangChain4jResponseMapperTest {

    private final LangChain4jResponseMapper mapper = new LangChain4jResponseMapper();

    @Test
    void shouldMapTextUsageAndProviderMetadata() {
        ChatResponse response = ChatResponse.builder()
                .aiMessage(AiMessage.from("answer"))
                .metadata(ChatResponseMetadata.builder()
                        .id("resp-1")
                        .modelName("gpt-4o")
                        .finishReason(FinishReason.STOP)
                        .tokenUsage(new TokenUsage(11, 22, 33))
                        .build())
                .build();

        LlmTextResult result = mapper.toDomain(response);

        assertEquals("answer", result.getText());
        assertEquals("STOP", result.getFinishReason());
        assertNotNull(result.getUsage());
        assertEquals(11, result.getUsage().getInputTokens());
        assertEquals(22, result.getUsage().getOutputTokens());
        assertEquals(33, result.getUsage().getTotalTokens());
        assertEquals("resp-1", result.getProviderMetadata().get("id"));
        assertEquals("resp-1", result.getProviderMetadata().get("metadataId"));
    }

    @Test
    void shouldAllowMissingUsageWithoutAffectingText() {
        ChatResponse response = ChatResponse.builder()
                .aiMessage(AiMessage.from("answer"))
                .finishReason(FinishReason.LENGTH)
                .build();

        LlmTextResult result = mapper.toDomain(response);

        assertEquals("answer", result.getText());
        assertEquals("LENGTH", result.getFinishReason());
        assertNull(result.getUsage());
    }
}
