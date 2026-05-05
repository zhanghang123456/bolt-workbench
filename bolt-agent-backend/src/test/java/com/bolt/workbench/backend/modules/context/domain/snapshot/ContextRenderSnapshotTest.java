package com.bolt.workbench.backend.modules.context.domain.snapshot;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ContextRenderSnapshotTest {

    @Test
    void shouldNotReplayWhenBufferIsNotStored() {
        // 即使有 hash 或统计信息，未保存正文时也不能回放 buffer。
        ContextRenderSnapshot snapshot = ContextRenderSnapshot.builder()
                .bufferText("<boltArtifact/>")
                .bufferTextStored(false)
                .bufferHash("hash")
                .build();

        assertFalse(snapshot.replayable());
    }

    @Test
    void shouldReplayWhenStoredBufferTextExists() {
        // 只有明确保存了非空 buffer 正文时才具备回放能力。
        ContextRenderSnapshot snapshot = ContextRenderSnapshot.builder()
                .bufferText("<boltArtifact/>")
                .bufferTextStored(true)
                .build();

        assertTrue(snapshot.replayable());
    }
}
