package com.bolt.workbench.backend.modules.context.domain.snapshot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ContextInputFingerprintTest {

    @Test
    void shouldCompareCombinedHash() {
        // 复用判断以 combinedHash 为准，避免局部 hash 相同导致误判。
        ContextInputFingerprint left = ContextInputFingerprint.builder().combinedHash("abc").build();
        ContextInputFingerprint same = ContextInputFingerprint.builder().combinedHash("abc").build();
        ContextInputFingerprint different = ContextInputFingerprint.builder().combinedHash("def").build();

        assertTrue(left.sameInput(same));
        assertFalse(left.sameInput(different));
        assertFalse(left.sameInput(null));
    }
}
