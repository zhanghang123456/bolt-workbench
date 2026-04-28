package com.bolt.workbench.backend.modules.model.api.mapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderSetting;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class ModelApiMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldMapModelListResultToCompatibilityResponse() throws Exception {
        ModelInfo modelInfo = new ModelInfo("gpt-4o-mini", "GPT-4o Mini", "OpenAI", 128000, 16384);
        ProviderInfo providerInfo = new ProviderInfo(
                "OpenAI",
                List.of(modelInfo),
                "https://platform.openai.com/api-keys",
                "Get API Key",
                "openai");
        ModelListResult result = new ModelListResult(List.of(modelInfo), List.of(providerInfo), providerInfo);

        ModelsResponseDto responseDto = ModelApiMapper.toModelsResponseDto(result);

        assertNotNull(responseDto);
        assertEquals(1, responseDto.getModelList().size());
        assertEquals("gpt-4o-mini", responseDto.getModelList().getFirst().getName());
        assertEquals(16384, responseDto.getModelList().getFirst().getMaxCompletionTokens());
        assertEquals(1, responseDto.getProviders().size());
        assertEquals("OpenAI", responseDto.getProviders().getFirst().getName());
        assertEquals("https://platform.openai.com/api-keys", responseDto.getProviders().getFirst().getApiKeyLink());
        assertEquals("OpenAI", responseDto.getDefaultProvider().getName());

        String providerJson = objectMapper.writeValueAsString(responseDto.getProviders().getFirst());
        assertTrue(providerJson.contains("\"getApiKeyLink\":\"https://platform.openai.com/api-keys\""));
    }

    @Test
    void shouldMapProviderSettingWithoutLeakingLegacyFieldName() {
        ProviderSetting providerSetting = new ProviderSetting(true, "https://example.com", "model-a,model-b");

        var dto = ModelApiMapper.toProviderSettingDto(providerSetting);

        assertNotNull(dto);
        assertEquals("https://example.com", dto.getBaseUrl());
        assertEquals("model-a,model-b", dto.getOpenAiLikeApiModels());
    }
}
