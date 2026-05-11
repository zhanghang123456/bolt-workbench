package com.bolt.workbench.backend.modules.model.domain.capability;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapabilitySupportTest {

    @Test
    void shouldContainContractRequiredValues() {
        // 契约要求的五种能力状态必须全部存在，避免后续序列化或判断遗漏。
        EnumSet<CapabilitySupport> supports = EnumSet.allOf(CapabilitySupport.class);

        assertTrue(supports.contains(CapabilitySupport.SUPPORTED));
        assertTrue(supports.contains(CapabilitySupport.UNSUPPORTED));
        assertTrue(supports.contains(CapabilitySupport.UNKNOWN));
        assertTrue(supports.contains(CapabilitySupport.PARTIAL));
        assertTrue(supports.contains(CapabilitySupport.EMULATED));
    }

    @Test
    void shouldKeepUnknownDistinctFromUnsupported() {
        // UNKNOWN 表示未知，不能被当作明确不支持。
        assertNotEquals(CapabilitySupport.UNKNOWN, CapabilitySupport.UNSUPPORTED);
        assertFalse(CapabilitySupport.UNKNOWN.supportsRequirement());
        assertTrue(CapabilitySupport.EMULATED.supportsRequirement());
    }
}
