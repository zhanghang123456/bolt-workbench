package com.bolt.workbench.backend.modules.context.application.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
import com.bolt.workbench.backend.modules.context.contract.dto.ContextPreparationMetadataDto;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFilePath;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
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

        ContextPreparationCommand command = ContextPreparationCommand.builder()
                .files(Map.of(
                        "src/App.tsx",
                        new WorkspaceFileInputDto("file", "const a = 1;", false, false, null),
                        "src/locked.tsx",
                        new WorkspaceFileInputDto("file", "secret", false, true, null)))
                .build();
        ContextPreparationResult result = ContextPreparationResult.builder()
                .enabled(true)
                .generatedSummary("summary")
                .contextBuffer("<boltArtifact id=\"code-content\" title=\"Code Content\" >x</boltArtifact>")
                .selectedRelativePaths(List.of("src/App.tsx"))
                .selectedFiles(List.of(new WorkspaceFile(
                        new WorkspaceFilePath("/home/project/src/App.tsx", "src/App.tsx"),
                        WorkspaceFileType.FILE,
                        "const a = 1;",
                        false,
                        false,
                        null)))
                .usage(ContextUsage.of(new LlmUsage(1, 2, 3), new LlmUsage(4, 5, 9)))
                .metadata(new ContextPreparationMetadataDto(true, null))
                .build();

        recorder.record(
                command,
                result,
                new RequestContext("trace-1", "req-1", null, null, "123", Map.of(), Map.of()),
                88L);

        ArgumentCaptor<ContextSnapshotRecord> snapshotCaptor = ArgumentCaptor.forClass(ContextSnapshotRecord.class);
        Mockito.verify(snapshotRepository).create(snapshotCaptor.capture());
        ContextSnapshotRecord snapshot = snapshotCaptor.getValue();
        assertEquals(88L, snapshot.getRunId());
        assertEquals(123L, snapshot.getConversationId());
        assertEquals(1, snapshot.getSelectedFileCount());
        assertEquals(2, snapshot.getTotalFileCount());
        assertEquals(1, snapshot.getLockedFileCount());
        assertFalse((Boolean) snapshot.getSnapshot().get("storesFullFileContent"));

        ArgumentCaptor<List<ContextSelectedFileRecord>> selectedCaptor = ArgumentCaptor.forClass(List.class);
        Mockito.verify(selectedFileRepository).createBatch(selectedCaptor.capture());
        ContextSelectedFileRecord selectedFile = selectedCaptor.getValue().get(0);
        assertEquals("src/App.tsx", selectedFile.getPath());
        assertTrue(selectedFile.getTokenEstimate() > 0);
        assertTrue(selectedFile.getContentHash() != null && !selectedFile.getContentHash().isBlank());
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

        recorder.record(
                ContextPreparationCommand.builder().files(Map.of()).build(),
                ContextPreparationResult.builder().enabled(false).metadata(new ContextPreparationMetadataDto(false, "disabled")).build(),
                new RequestContext("trace-2", "req-2", null, null, null, Map.of(), Map.of()),
                null);

        Mockito.verify(snapshotRepository).create(any());
        Mockito.verifyNoInteractions(selectedFileRepository);
    }
}
