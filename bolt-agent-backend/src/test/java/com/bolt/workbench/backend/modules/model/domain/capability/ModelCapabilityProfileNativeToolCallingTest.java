package com.bolt.workbench.backend.modules.model.domain.capability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * native tool calling 能力诊断 focused test。
 * UNKNOWN 不再阻断 native 主路径，只有明确 UNSUPPORTED/null 不能视为支持。
 */
class ModelCapabilityProfileNativeToolCallingTest {

    @Test
    void shouldTreatSupportedAndUnknownAsNativeToolCallingUsableForDiagnostics() {
        // SUPPORTED/UNKNOWN 都不阻断 native mode；UNKNOWN 仅作为诊断风险记录。
        assertTrue(ModelCapabilityProfile.isNativeToolCallingSupported(CapabilitySupport.SUPPORTED));
        assertTrue(ModelCapabilityProfile.isNativeToolCallingSupported(CapabilitySupport.UNKNOWN));
    }

    @Test
    void shouldRejectUnsupportedAndNullForNativeToolCallingDiagnostic() {
        // 明确 UNSUPPORTED 或 null 才不能被诊断为支持。
        assertFalse(ModelCapabilityProfile.isNativeToolCallingSupported(CapabilitySupport.UNSUPPORTED));
        assertFalse(ModelCapabilityProfile.isNativeToolCallingSupported(null));
    }

    @Test
    void shouldExposeInstanceGateConsistentWithStaticGate() {
        // 实例方法与静态方法行为必须一致，便于在 profile 已加载时直接使用。
        ModelCapabilityProfile supported = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();
        ModelCapabilityProfile unknown = ModelCapabilityProfile.unknown("openai", "gpt-test");

        assertTrue(supported.isNativeToolCallingSupported());
        assertTrue(unknown.isNativeToolCallingSupported());
        assertFalse(unknown.isStrictToolCallingSupported());
    }
}
