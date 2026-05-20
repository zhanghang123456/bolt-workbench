package com.bolt.workbench.backend.modules.context.application.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
import com.bolt.workbench.backend.modules.context.contract.dto.ContextPreparationMetadataDto;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextRenderSnapshot;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFile;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshot;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotMetadata;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotStatus;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;

class DefaultContextSnapshotRecorderTest {

    /**
     * 默认仅记录最小字段和文件元数据，不保存完整文件内容。
     */
    @Test
    void shouldPersistMinimalSnapshotWithoutFullFileContent() {
        ContextSnapshotRepository snapshotRepository = Mockito.mock(ContextSnapshotRepository.class);
        ContextSelectedFileRepository selectedFileRepository = Mockito.mock(ContextSelectedFileRepository.class);
        DbTimeProvider dbTimeProvider = Mockito.mock(DbTimeProvider.class);
        DefaultContextSnapshotRecorder recorder = new DefaultContextSnapshotRecorder(
                snapshotRepository,
                selectedFileRepository,
                dbTimeProvider);
        OffsetDateTime now = OffsetDateTime.parse("2026-05-04T10:00:00+08:00");
        Mockito.when(dbTimeProvider.now()).thenReturn(now);
        Mockito.when(snapshotRepository.create(any())).thenAnswer(invocation -> {
            ContextSnapshotRecord input = invocation.getArgument(0);
            input.setId(99L);
            return input;
        });

        ContextSnapshot snapshotInput = ContextSnapshot.builder()
                .summary("summary")
                .status(ContextSnapshotStatus.COMPLETED)
                .renderSnapshot(ContextRenderSnapshot.builder().bufferText("ctx").bufferTextStored(true).build())
                .selectedFiles(List.of(ContextSelectedFile.builder()
                        .path("src/App.tsx")
                        .fileType(WorkspaceFileType.FILE)
                        .selectionSource(ContextSelectionSource.LLM_SELECTOR)
                        .reason("selected")
                        .selected(true)
                        .included(true)
                        .charCount(12)
                        .estimatedTokens(3)
                        .contentHash("hash")
                        .build()))
                .metadata(ContextSnapshotMetadata.builder()
                        .totalFileCount(2)
                        .lockedFileCount(1)
                        .ignoredFileCount(0)
                        .summaryPromptTemplateVersion("in-memory-current")
                        .contextPolicyVersion("context-policy-v1")
                        .build())
                .build();

        recorder.record(snapshotInput);

        ArgumentCaptor<ContextSnapshotRecord> snapshotCaptor = ArgumentCaptor.forClass(ContextSnapshotRecord.class);
        Mockito.verify(snapshotRepository).create(snapshotCaptor.capture());
        ContextSnapshotRecord snapshot = snapshotCaptor.getValue();
        assertEquals(1, snapshot.getSelectedFileCount());
        assertEquals(2, snapshot.getTotalFileCount());
        assertEquals(1, snapshot.getLockedFileCount());
        assertFalse((Boolean) snapshot.getSnapshot().get("storesFullFileContent"));
        assertEquals("in-memory-current", snapshot.getSnapshot().get("summaryPromptTemplateVersion"));
        assertEquals("context-policy-v1", snapshot.getSnapshot().get("contextPolicyVersion"));

        ArgumentCaptor<List<ContextSelectedFileRecord>> selectedCaptor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(selectedFileRepository).createBatch(selectedCaptor.capture());
        ContextSelectedFileRecord selectedFile = selectedCaptor.getValue().get(0);
        assertEquals("src/App.tsx", selectedFile.getPath());
        assertTrue(selectedFile.getTokenEstimate() > 0);
        assertTrue(selectedFile.getContentHash() != null && !selectedFile.getContentHash().isBlank());
    }

    /**
     * 旧兼容入口必须把 ChatRun 事实透传到 snapshot，避免真实 chat context 链路写出孤儿快照。
     */
    @Test
    void shouldCarryRunFactsWhenRecordingLegacyPreparationResult() {
        ContextSnapshotRepository snapshotRepository = Mockito.mock(ContextSnapshotRepository.class);
        ContextSelectedFileRepository selectedFileRepository = Mockito.mock(ContextSelectedFileRepository.class);
        DbTimeProvider dbTimeProvider = Mockito.mock(DbTimeProvider.class);
        DefaultContextSnapshotRecorder recorder = new DefaultContextSnapshotRecorder(
                snapshotRepository,
                selectedFileRepository,
                dbTimeProvider);
        Mockito.when(dbTimeProvider.now()).thenReturn(OffsetDateTime.parse("2026-05-04T10:00:00+08:00"));
        Mockito.when(snapshotRepository.create(any())).thenAnswer(invocation -> {
            ContextSnapshotRecord input = invocation.getArgument(0);
            input.setId(123L);
            return input;
        });

        ContextPreparationCommand command = ContextPreparationCommand.builder()
                .runId(ChatRunId.fromLong(1001L))
                .conversationId(ChatConversationId.fromLong(2002L))
                .requestMessageId(ChatMessageId.fromLong(3003L))
                .traceContext("trace-command")
                .modelSelection(new ModelSelection("Google", "gemini-2.5-flash"))
                .chatMode("build")
                .files(Map.of("src/App.tsx", new WorkspaceFileInputDto("file", "content", false, false, null)))
                .build();
        ContextPreparationResult result = ContextPreparationResult.builder()
                .enabled(true)
                .summary("summary")
                .contextBuffer("<boltArtifact id=\"code-content\" title=\"Code Content\"></boltArtifact>")
                .selectedFiles(List.of(new WorkspaceFile(
                        new WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                        WorkspaceFileType.FILE,
                        "export const value = 1;",
                        false,
                        false,
                        null)))
                .usage(ContextUsage.builder()
                        .totalUsage(new LlmUsage(10, 5, 15))
                        .build())
                .metadata(new ContextPreparationMetadataDto(true, null))
                .build();

        Long snapshotId = recorder.record(
                command,
                result,
                new RequestContext("trace-request", "req-1", null, null, null, Map.of(), Map.of()),
                9999L);

        assertEquals(123L, snapshotId);
        ArgumentCaptor<ContextSnapshotRecord> snapshotCaptor = ArgumentCaptor.forClass(ContextSnapshotRecord.class);
        Mockito.verify(snapshotRepository).create(snapshotCaptor.capture());
        ContextSnapshotRecord snapshot = snapshotCaptor.getValue();
        assertEquals(1001L, snapshot.getRunId());
        assertEquals(2002L, snapshot.getConversationId());
        assertEquals(3003L, snapshot.getSnapshot().get("requestMessageId"));
        assertEquals("Google", snapshot.getSnapshot().get("provider"));
        assertEquals("gemini-2.5-flash", snapshot.getSnapshot().get("model"));
        assertEquals("build", snapshot.getSnapshot().get("chatMode"));
        assertEquals(1, snapshot.getSnapshot().get("candidateFileCount"));
        assertEquals(1, snapshot.getSnapshot().get("includedFileCount"));
        assertEquals(7, snapshot.getSnapshot().get("summaryCharCount"));
        assertTrue((Integer) snapshot.getSnapshot().get("estimatedInputTokens") > 0);

        ArgumentCaptor<List<ContextSelectedFileRecord>> selectedCaptor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(selectedFileRepository).createBatch(selectedCaptor.capture());
        ContextSelectedFileRecord selectedFile = selectedCaptor.getValue().get(0);
        assertEquals(1001L, selectedFile.getRunId());
        assertEquals(2002L, selectedFile.getConversationId());
    }

    /**
     * 任一持久化异常都必须被吞掉，避免污染 chat 主流程。
     */
    @Test
    void shouldSwallowPersistenceFailure() {
        ContextSnapshotRepository snapshotRepository = Mockito.mock(ContextSnapshotRepository.class);
        ContextSelectedFileRepository selectedFileRepository = Mockito.mock(ContextSelectedFileRepository.class);
        DbTimeProvider dbTimeProvider = Mockito.mock(DbTimeProvider.class);
        DefaultContextSnapshotRecorder recorder = new DefaultContextSnapshotRecorder(
                snapshotRepository,
                selectedFileRepository,
                dbTimeProvider);
        Mockito.when(dbTimeProvider.now()).thenReturn(OffsetDateTime.parse("2026-05-04T10:00:00+08:00"));
        Mockito.when(snapshotRepository.create(any())).thenThrow(new IllegalStateException("db down"));

        recorder.record(ContextSnapshot.builder()
                .status(ContextSnapshotStatus.SKIPPED)
                .metadata(ContextSnapshotMetadata.builder().totalFileCount(0).build())
                .build());

        Mockito.verify(snapshotRepository).create(any());
        Mockito.verifyNoInteractions(selectedFileRepository);
    }
}
