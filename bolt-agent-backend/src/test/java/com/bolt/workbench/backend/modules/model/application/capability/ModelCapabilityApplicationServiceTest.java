package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelCapabilityApplicationServiceTest {

    private final ModelCapabilityApplicationService service = new ModelCapabilityApplicationService();

    @Test
    void shouldReportUnknownAsWarningInWarnMode() {
        // warn 模式下未知能力应保留 unknown 语义，而不是伪装成不支持。
        ModelCapabilityValidationResult result = service.validate(
                baseProfile().toBuilder().streaming(CapabilitySupport.UNKNOWN).build(),
                ModelCapabilityRequirement.builder().requiresStreaming(true).build(),
                ModelCapabilityValidationMode.WARN);

        assertTrue(result.hasWarnings());
        assertEquals("model.capability.unknown", result.getWarnings().getFirst().getCode());
        assertEquals(CapabilitySupport.UNKNOWN, result.getWarnings().getFirst().getActualValue());
    }

    @Test
    void shouldReportUnsupportedAsViolationInStrictMode() {
        // strict 模式下明确不支持的能力应产出 violation，供上层决定阻断。
        ModelCapabilityValidationResult result = service.validate(
                baseProfile().toBuilder().toolCalling(CapabilitySupport.UNSUPPORTED).build(),
                ModelCapabilityRequirement.builder().requiresToolCalling(true).build(),
                ModelCapabilityValidationMode.STRICT);

        assertTrue(result.hasViolations());
        assertEquals("model.capability.unsupported", result.getViolations().getFirst().getCode());
        assertEquals(CapabilitySupport.UNSUPPORTED, result.getViolations().getFirst().getActualValue());
    }

    private ModelCapabilityProfile baseProfile() {
        // 构造一个默认可用的画像，便于只覆盖当前测试关心的单项能力。
        return ModelCapabilityProfile.builder()
                .provider("OpenAI")
                .model("gpt-4.1")
                .streaming(CapabilitySupport.SUPPORTED)
                .toolCalling(CapabilitySupport.SUPPORTED)
                .structuredOutput(CapabilitySupport.SUPPORTED)
                .jsonMode(CapabilitySupport.SUPPORTED)
                .vision(CapabilitySupport.SUPPORTED)
                .imageInput(CapabilitySupport.SUPPORTED)
                .imageOutput(CapabilitySupport.UNSUPPORTED)
                .reasoning(CapabilitySupport.SUPPORTED)
                .embeddings(CapabilitySupport.UNSUPPORTED)
                .rerank(CapabilitySupport.UNSUPPORTED)
                .contextWindow(128_000)
                .maxOutputTokens(16_384)
                .codingCapability(CodingCapability.builder()
                        .recommended(true)
                        .confidence(CapabilityConfidence.VERIFIED)
                        .rationale("适合编码")
                        .build())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.VERIFIED)
                .capabilitySource(ModelCapabilitySource.PROVIDER_METADATA)
                .supportedTaskType(ModelTaskType.GENERAL)
                .build();
    }
}
