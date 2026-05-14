package com.bolt.workbench.backend.modules.llm.api.mapper;

import com.bolt.workbench.backend.common.dto.CommonRequestMetadataDto;
import com.bolt.workbench.backend.common.dto.ModelSelectionDto;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.bolt.workbench.backend.contract.parser.BoltContractMessageParser;
import com.bolt.workbench.backend.modules.llm.api.dto.EnhancePromptRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmCallRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmProviderDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmRuntimeOptionsDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.LlmCallResponseDto;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmApiMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LlmApiMapper mapper = new LlmApiMapper(new BoltContractMessageParser());

    @Test
    void shouldPreferExplicitModelSelectionOverLegacyFields() {
        LlmCallRequestDto request = new LlmCallRequestDto(
                "system",
                "message",
                "legacy-model",
                new LlmProviderDto("LegacyProvider", "Legacy", "legacy"),
                null,
                Map.of("LegacyProvider", "key"),
                new ModelSelectionDto("OpenAI", "gpt-4o"),
                new ProviderConfigRefDto("OpenAI", "default"),
                new CommonRequestMetadataDto("trace-1", "req-1", "1.0.0", "ws-1", "conv-1", Map.of()),
                new LlmRuntimeOptionsDto(0.7, 128, 64, true, false));

        var command = mapper.toExecutionCommand(request);

        assertEquals("OpenAI", command.getModelSelection().getProvider());
        assertEquals("gpt-4o", command.getModelSelection().getModel());
        assertEquals("OpenAI", command.getProviderName());
        assertEquals(Boolean.FALSE, command.getOptions().getStreamOutput());
        assertEquals("trace-1", command.getRequestContext().getTraceId());
        assertEquals(new ModelSelection("OpenAI", "gpt-4o"), command.getModelSelection());
    }

    @Test
    void shouldMapLegacyModelAndProviderToCommandSelection() {
        LlmCallRequestDto request = new LlmCallRequestDto(
                null,
                "Write code",
                "deepseek-chat",
                new LlmProviderDto("DeepSeek", null, null),
                true,
                Map.of(),
                null,
                null,
                null,
                new LlmRuntimeOptionsDto(0.2, 512, null, null, true));

        var command = mapper.toExecutionCommand(request);

        assertEquals("DeepSeek", command.getModelSelection().getProvider());
        assertEquals("deepseek-chat", command.getModelSelection().getModel());
        assertEquals(Boolean.TRUE, command.getOptions().getStreamOutput());
        assertEquals("Write code", command.getPrompt().getMessages().getFirst().getContent());
    }

    @Test
    void shouldFallbackToMessagePrefixesWhenLegacyFieldsMissing() {
        EnhancePromptRequestDto request = new EnhancePromptRequestDto(
                "[Model: gpt-4.1]\n\n[Provider: OpenAI]\n\nPolish this prompt",
                null,
                null,
                Map.of(),
                null,
                null,
                null,
                null);

        var command = mapper.toPromptEnhancementCommand(request);

        assertEquals("OpenAI", command.getModelSelection().getProvider());
        assertEquals("gpt-4.1", command.getModelSelection().getModel());
        assertEquals("Polish this prompt", command.getOriginalPrompt());
        assertFalse(command.getOptions().getStreamOutput());
    }

    @Test
    void shouldAllowLlmCallModelMissingForRuntimeProfileDefault() {
        LlmCallRequestDto request = new LlmCallRequestDto(
                null,
                "Hello",
                null,
                new LlmProviderDto("OpenAI", null, null),
                null,
                Map.of(),
                null,
                null,
                null,
                null);

        var command = mapper.toExecutionCommand(request);

        assertEquals("OpenAI", command.getModelSelection().getProvider());
        assertEquals(null, command.getModelSelection().getModel());
    }

    @Test
    void shouldAllowEnhancerModelMissingForRuntimeProfileDefault() {
        EnhancePromptRequestDto request = new EnhancePromptRequestDto(
                "Polish this prompt",
                null,
                new LlmProviderDto("OpenAI", null, null),
                Map.of(),
                null,
                null,
                null,
                null);

        var command = mapper.toPromptEnhancementCommand(request);

        assertEquals("OpenAI", command.getModelSelection().getProvider());
        assertEquals(null, command.getModelSelection().getModel());
    }

    @Test
    void shouldThrowBizExceptionWhenProviderMissing() {
        EnhancePromptRequestDto request = new EnhancePromptRequestDto(
                "Hello",
                "gpt-4o-mini",
                null,
                Map.of(),
                null,
                null,
                null,
                null);

        BizException exception = assertThrows(BizException.class, () -> mapper.toPromptEnhancementCommand(request));

        assertEquals("Provider is required", exception.getMessage());
    }

    @Test
    void shouldSerializeResponseWithTopLevelText() throws Exception {
        LlmExecutionResult result = new LlmExecutionResult(
                "answer",
                "stop",
                new LlmUsage(11, 22, 33),
                Map.of("provider", "OpenAI"),
                new CommonResponseMetadataDto("trace-1", "req-1", Map.of("source", "test")));

        LlmCallResponseDto responseDto = mapper.toResponseDto(result);
        String json = objectMapper.writeValueAsString(responseDto);

        assertNotNull(responseDto.getUsage());
        assertTrue(json.contains("\"text\":\"answer\""));
        assertTrue(json.contains("\"finishReason\":\"stop\""));
        assertTrue(json.contains("\"inputTokens\":11"));
    }
}
