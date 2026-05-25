package com.bolt.workbench.backend.modules.model.api.mapper;

import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityWarning;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderSetting;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelApiMapperTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 验证 mapper 在保留旧字段的同时追加 capability/validation 字段，不破坏原 JSON 结构。
     */
    @Test
    void shouldMapModelListResultToCompatibilityResponse() throws Exception {
        ModelInfo modelInfo = new ModelInfo("gpt-4o-mini", "GPT-4o Mini", "OpenAI", 128000, 16384);
        ProviderInfo providerInfo = new ProviderInfo(
                "OpenAI",
                List.of(modelInfo),
                "https://platform.openai.com/api-keys",
                "Get API Key",
                "openai");
        ModelListResult result = new ModelListResult(
                List.of(modelInfo),
                List.of(providerInfo),
                providerInfo,
                Map.of("OpenAI:gpt-4o-mini", capabilityProfile()),
                Map.of("OpenAI:gpt-4o-mini", validationResult()),
                Map.of("OpenAI", ModelDiscoveryResult.succeeded(
                        "OpenAI",
                        ModelDiscoveryMode.CREDENTIAL_REQUIRED,
                        true,
                        List.of(modelInfo))));

        ModelsResponseDto responseDto = ModelApiMapper.toModelsResponseDto(result);

        assertNotNull(responseDto);
        assertEquals(1, responseDto.getModelList().size());
        assertEquals("gpt-4o-mini", responseDto.getModelList().getFirst().getName());
        assertEquals(16384, responseDto.getModelList().getFirst().getMaxCompletionTokens());
        assertEquals(CapabilitySupport.SUPPORTED, responseDto.getModelList().getFirst().getCapability().getToolCalling());
        assertEquals(CapabilitySupport.SUPPORTED, responseDto.getModelList().getFirst().getCapability().getStrictToolCalling());
        assertEquals(CapabilitySupport.UNKNOWN, responseDto.getModelList().getFirst().getCapability().getToolCallStreaming());
        assertEquals(CapabilitySupport.UNSUPPORTED, responseDto.getModelList().getFirst().getCapability().getJsonSchemaResponse());
        assertEquals("model.capability.unknown", responseDto.getModelList().getFirst().getValidation().getWarnings().getFirst().getCode());
        assertEquals(1, responseDto.getProviders().size());
        assertEquals("OpenAI", responseDto.getProviders().getFirst().getName());
        assertEquals("https://platform.openai.com/api-keys", responseDto.getProviders().getFirst().getApiKeyLink());
        assertEquals("OpenAI", responseDto.getDefaultProvider().getName());
        assertEquals(1, responseDto.getProviderDiscovery().size());
        assertEquals("OpenAI", responseDto.getProviderDiscovery().getFirst().getProvider());
        assertTrue(responseDto.getProviderDiscovery().getFirst().isDynamicDiscoveryAttempted());
        assertTrue(responseDto.getProviderDiscovery().getFirst().isDynamicDiscoverySucceeded());
        assertEquals(ModelDiscoveryMode.CREDENTIAL_REQUIRED, responseDto.getProviderDiscovery().getFirst().getModelDiscoveryMode());

        String body = objectMapper.writeValueAsString(responseDto);
        assertTrue(body.startsWith("{\"modelList\":"));
        assertTrue(body.contains("\"maxCompletionTokens\":16384"));
        assertTrue(body.contains("\"capability\""));
        assertTrue(body.contains("\"strictToolCalling\":\"SUPPORTED\""));
        assertTrue(body.contains("\"toolCallStreaming\":\"UNKNOWN\""));
        assertTrue(body.contains("\"jsonSchemaResponse\":\"UNSUPPORTED\""));
        assertTrue(body.contains("\"validation\""));
        assertTrue(body.contains("\"providerDiscovery\""));
        assertTrue(body.contains("\"getApiKeyLink\":\"https://platform.openai.com/api-keys\""));
    }

    /**
     * 验证 provider setting 兼容映射不受本次 capability 扩展影响。
     */
    @Test
    void shouldMapProviderSettingWithoutLeakingLegacyFieldName() {
        ProviderSetting providerSetting = new ProviderSetting(true, "https://example.com", "model-a,model-b");

        var dto = ModelApiMapper.toProviderSettingDto(providerSetting);

        assertNotNull(dto);
        assertEquals("https://example.com", dto.getBaseUrl());
        assertEquals("model-a,model-b", dto.getOpenAiLikeApiModels());
    }

    /**
     * 构造一个带 coding 标记的能力画像，覆盖目录 additive 字段映射。
     */
    private ModelCapabilityProfile capabilityProfile() {
        return ModelCapabilityProfile.builder()
                .provider("OpenAI")
                .model("gpt-4o-mini")
                .streaming(CapabilitySupport.SUPPORTED)
                .toolCalling(CapabilitySupport.SUPPORTED)
                .strictToolCalling(CapabilitySupport.SUPPORTED)
                .toolCallStreaming(CapabilitySupport.UNKNOWN)
                .jsonSchemaResponse(CapabilitySupport.UNSUPPORTED)
                .structuredOutput(CapabilitySupport.SUPPORTED)
                .jsonMode(CapabilitySupport.SUPPORTED)
                .vision(CapabilitySupport.UNKNOWN)
                .imageInput(CapabilitySupport.UNKNOWN)
                .imageOutput(CapabilitySupport.UNSUPPORTED)
                .reasoning(CapabilitySupport.SUPPORTED)
                .embeddings(CapabilitySupport.UNSUPPORTED)
                .rerank(CapabilitySupport.UNSUPPORTED)
                .contextWindow(128000)
                .maxOutputTokens(16384)
                .codingCapability(CodingCapability.builder()
                        .recommended(true)
                        .confidence(CapabilityConfidence.DECLARED)
                        .rationale("适合编码")
                        .build())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .capabilitySource(ModelCapabilitySource.PROVIDER_METADATA)
                .build();
    }

    /**
     * 构造 warning 结果，验证 mapper 会按 additive 结构输出校验信息。
     */
    private ModelCapabilityValidationResult validationResult() {
        return ModelCapabilityValidationResult.builder()
                .warning(ModelCapabilityWarning.builder()
                        .code("model.capability.unknown")
                        .fieldName("vision")
                        .message("vision 未声明")
                        .requiredValue(CapabilitySupport.SUPPORTED)
                        .actualValue(CapabilitySupport.UNKNOWN)
                        .build())
                .build();
    }
}
