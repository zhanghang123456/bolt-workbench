package com.bolt.workbench.backend.modules.context.domain.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ContextSnapshotIdTest {

    @Test
    void shouldRejectInvalidId() {
        // 快照主键必须是正整数，避免无效持久化标识污染领域对象。
        assertThrows(IllegalArgumentException.class, () -> ContextSnapshotId.of(null));
        assertThrows(IllegalArgumentException.class, () -> ContextSnapshotId.of(0L));
        assertThrows(IllegalArgumentException.class, () -> ContextSnapshotId.of(-1L));
    }

    @Test
    void shouldExposeStringValue() {
        // 字符串形式用于后续 annotation metadata 或 trace 引用。
        assertEquals("42", ContextSnapshotId.of(42L).asString());
    }
}
