package com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSelectedFilePo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSnapshotPo;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ContextSnapshotPersistenceConverterTest {

    private final ContextSnapshotPersistenceConverter converter =
            new ContextSnapshotPersistenceConverter(new JsonColumnMapper(new ObjectMapper()));

    /**
     * 验证 bufferTextStored=false 时不会写入 context_buffer_text，并且关键检索列可从 snapshot 提取。
     */
    @Test
    void shouldNotPersistBufferTextWhenBufferStoredFalse() {
        ContextSnapshotRecord record = ContextSnapshotRecord.builder()
                .id(1L)
                .runId(2L)
                .conversationId(3L)
                .summaryText("summary")
                .contextBufferText("<boltArtifact/>")
                .selectedFileCount(2)
                .totalFileCount(5)
                .ignoredFileCount(1)
                .lockedFileCount(1)
                .usage(Map.of("totalTokens", 123))
                .snapshot(Map.of(
                        "status", "COMPLETED",
                        "bufferTextStored", false,
                        "bufferHash", "buf-hash",
                        "inputFingerprint", "fp",
                        "messagesHash", "m-hash",
                        "trace", Map.of("traceId", "t-1")))
                .createdAt(OffsetDateTime.parse("2026-05-05T10:00:00+08:00"))
                .build();

        AgentContextSnapshotPo po = converter.toSnapshotPo(record);

        assertNull(po.getContextBufferText());
        assertFalse(po.getContextBufferStored());
        assertEquals("fp", po.getInputFingerprint());
        assertEquals("m-hash", po.getMessagesHash());
        assertTrue(po.getTraceJson().contains("traceId"));
        assertTrue(po.getMetadataJson().contains("bufferTextStored"));
    }

    /**
     * 诊断 JSON 中异常数值字符串应降级为空值，避免单个脏字段打断 snapshot 落库。
     */
    @Test
    void shouldIgnoreMalformedNumericSnapshotFields() {
        ContextSnapshotRecord record = ContextSnapshotRecord.builder()
                .id(1L)
                .runId(2L)
                .snapshot(Map.of(
                        "estimatedInputTokens", "[REDACTED]",
                        "summaryLatencyMs", "not-a-long"))
                .createdAt(OffsetDateTime.parse("2026-05-05T10:00:00+08:00"))
                .build();

        AgentContextSnapshotPo po = converter.toSnapshotPo(record);

        assertEquals(0, po.getEstimatedInputTokens());
        assertNull(po.getSummaryLatencyMs());
    }

    /**
     * 验证选中文件的 selected/included/truncated 等字段可完整往返。
     */
    @Test
    void shouldRoundTripSelectedFileFlagsAndJsonMetadata() {
        ContextSelectedFileRecord record = ContextSelectedFileRecord.builder()
                .id(10L)
                .snapshotId(20L)
                .runId(30L)
                .conversationId(40L)
                .path("src/App.tsx")
                .normalizedPath("src/App.tsx")
                .fileType("file")
                .selectionSource("LLM_SELECTOR")
                .selectionRank(1)
                .reason("selected")
                .selected(true)
                .included(false)
                .truncated(true)
                .truncationReason("max_tokens")
                .charCount(400)
                .tokenEstimate(100)
                .contentHash("hash-1")
                .metadata(Map.of("score", 0.98))
                .createdAt(OffsetDateTime.parse("2026-05-05T10:00:00+08:00"))
                .build();

        AgentContextSelectedFilePo po = converter.toSelectedFilePo(record);
        ContextSelectedFileRecord restored = converter.toSelectedFileRecord(po);

        assertEquals("src/App.tsx", restored.getNormalizedPath());
        assertTrue(restored.getSelected());
        assertFalse(restored.getIncluded());
        assertTrue(restored.getTruncated());
        assertEquals("max_tokens", restored.getTruncationReason());
        assertEquals(100, restored.getTokenEstimate());
        assertEquals(0.98, restored.getMetadata().get("score"));
    }
}
