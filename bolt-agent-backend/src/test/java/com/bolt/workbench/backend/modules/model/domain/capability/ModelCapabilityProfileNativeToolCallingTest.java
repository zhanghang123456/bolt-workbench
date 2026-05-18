package com.bolt.workbench.backend.modules.model.domain.capability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T07 第一小阶段：native tool calling 能力闸门 focused test。
 * 严格三态：仅 SUPPORTED 视为支持；UNSUPPORTED / UNKNOWN / null 一律不支持。
 */
class ModelCapabilityProfileNativeToolCallingTest {

    @Test
    void shouldOnlyTreatSupportedAsNativeToolCallingSupported() {
        // SUPPORTED 是唯一允许进入 native tool calling 路径的能力状态。
        assertTrue(ModelCapabilityProfile.isNativeToolCallingSupported(CapabilitySupport.SUPPORTED));
    }

    @Test
    void shouldRejectUnsupportedUnknownAndNullForNativeToolCalling() {
        // UNSUPPORTED / UNKNOWN / null 一律视为不支持，避免未知被当作支持。
        assertFalse(ModelCapabilityProfile.isNativeToolCallingSupported(CapabilitySupport.UNSUPPORTED));
        assertFalse(ModelCapabilityProfile.isNativeToolCallingSupported(CapabilitySupport.UNKNOWN));
        assertFalse(ModelCapabilityProfile.isNativeToolCallingSupported(null));
    }

    @Test
    void shouldExposeInstanceGateConsistentWithStaticGate() {
        // 实例方法与静态方法行为必须一致，便于在 profile 已加载时直接使用。
        ModelCapabilityProfile supported = ModelCapabilityProfile.unknown("openai", "gpt-test")
                .toBuilder().toolCalling(CapabilitySupport.SUPPORTED).build();
        ModelCapabilityProfile unknown = ModelCapabilityProfile.unknown("openai", "gpt-test");

        assertTrue(supported.isNativeToolCallingSupported());
        assertFalse(unknown.isNativeToolCallingSupported());
    }
}
