package com.bolt.workbench.backend.modules.model.domain.capability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CapabilitySupportTest {

    @Test
    void shouldKeepUnknownDistinctFromUnsupported() {
        // UNKNOWN 表示未知，不能被当作明确不支持。
        assertNotEquals(CapabilitySupport.UNKNOWN, CapabilitySupport.UNSUPPORTED);
        assertFalse(CapabilitySupport.UNKNOWN.supportsRequirement());
        assertTrue(CapabilitySupport.EMULATED.supportsRequirement());
    }
}
