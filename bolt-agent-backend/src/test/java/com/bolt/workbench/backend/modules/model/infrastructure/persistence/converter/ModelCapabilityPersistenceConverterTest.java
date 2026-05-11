package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityOverrideRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelModality;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ModelCapabilityPersistenceConverterTest {

    private final ModelCapabilityPersistenceConverter converter =
            new ModelCapabilityPersistenceConverter(new ObjectMapper());

    /**
     * 验证 catalog 记录可完整往返，重点覆盖能力枚举与集合字段。
     */
    @Test
    void shouldRoundTripCatalogRecordWithCapabilityCollections() {
        ModelCapabilityCatalogRecord record = ModelCapabilityCatalogRecord.builder()
                .id(101L)
                .profile(fullProfile())
                .build();

        ModelCapabilityCatalogRecord restored = converter.toCatalogRecord(converter.toCatalogPo(record));

        assertEquals("OpenAI", restored.provider());
        assertEquals("gpt-4.1", restored.model());
        assertEquals(CapabilitySupport.SUPPORTED, restored.getProfile().getStructuredOutput());
        assertEquals(ModelLifecycleStatus.AVAILABLE, restored.getProfile().getLifecycleStatus());
        assertTrue(restored.getProfile().getSupportedTaskTypes().contains(ModelTaskType.CODING));
        assertTrue(restored.getProfile().getInputModalities().contains(ModelModality.TEXT));
        assertEquals("适合作为默认编码模型", restored.getProfile().getCodingCapability().getRationale());
    }

    /**
     * 验证 override 的空字段不会被误补默认值，便于后续做部分覆盖。
     */
    @Test
    void shouldKeepNullFieldsForPartialOverride() {
        ModelCapabilityOverrideRecord record = ModelCapabilityOverrideRecord.builder()
                .id(202L)
                .profile(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model("gpt-4.1-mini")
                        .lifecycleStatus(ModelLifecycleStatus.DISABLED)
                        .capabilitySource(ModelCapabilitySource.MANUAL_OVERRIDE)
                        .build())
                .build();

        ModelCapabilityOverrideRecord restored = converter.toOverrideRecord(converter.toOverridePo(record));

        assertEquals(ModelLifecycleStatus.DISABLED, restored.getProfile().getLifecycleStatus());
        assertEquals(ModelCapabilitySource.MANUAL_OVERRIDE, restored.getProfile().getCapabilitySource());
        assertNull(restored.getProfile().getStreaming());
        assertNull(restored.getProfile().getCodingCapability());
        assertTrue(restored.getProfile().getSupportedTaskTypes().isEmpty());
    }

    /**
     * 构造完整画像样例，便于验证枚举与集合字段的持久化映射。
     */
    private ModelCapabilityProfile fullProfile() {
        return ModelCapabilityProfile.builder()
                .provider("OpenAI")
                .model("gpt-4.1")
                .streaming(CapabilitySupport.SUPPORTED)
                .toolCalling(CapabilitySupport.SUPPORTED)
                .structuredOutput(CapabilitySupport.SUPPORTED)
                .jsonMode(CapabilitySupport.EMULATED)
                .vision(CapabilitySupport.PARTIAL)
                .imageInput(CapabilitySupport.SUPPORTED)
                .imageOutput(CapabilitySupport.UNSUPPORTED)
                .reasoning(CapabilitySupport.SUPPORTED)
                .embeddings(CapabilitySupport.UNKNOWN)
                .rerank(CapabilitySupport.UNSUPPORTED)
                .contextWindow(128000)
                .maxOutputTokens(16384)
                .codingCapability(CodingCapability.builder()
                        .recommended(true)
                        .confidence(CapabilityConfidence.VERIFIED)
                        .rationale("适合作为默认编码模型")
                        .build())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                .supportedTaskTypes(Set.of(ModelTaskType.GENERAL, ModelTaskType.CODING))
                .inputModalities(Set.of(ModelModality.TEXT, ModelModality.IMAGE))
                .outputModalities(Set.of(ModelModality.TEXT, ModelModality.STRUCTURED_DATA))
                .build();
    }
}
