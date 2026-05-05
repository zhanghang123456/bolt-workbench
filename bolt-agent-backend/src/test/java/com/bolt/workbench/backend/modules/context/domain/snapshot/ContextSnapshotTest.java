package com.bolt.workbench.backend.modules.context.domain.snapshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContextSnapshotTest {

    @Test
    void shouldDeriveCountsWarningsErrorsAndBufferState() {
        // 聚合根只做事实派生，不触发持久化、选择文件或渲染 buffer。
        ContextPreparationTrace trace = ContextPreparationTrace.of(
                List.of(ContextPreparationStageRecord.builder()
                        .stage(ContextPreparationStage.CREATED)
                        .status("complete")
                        .build()),
                List.of(ContextPreparationWarning.builder()
                        .stage(ContextPreparationStage.FILE_SELECTION_COMPLETED)
                        .code("EMPTY_REASON")
                        .message("reason missing")
                        .build()),
                List.of(ContextPreparationError.builder()
                        .stage(ContextPreparationStage.BUFFER_RENDER_FAILED)
                        .code("RENDER_FAILED")
                        .message("render failed")
                        .build()));
        ContextSelectedFile selectedOnly = ContextSelectedFile.builder()
                .path("src/A.java")
                .normalizedPath("src/A.java")
                .fileType(WorkspaceFileType.FILE)
                .selectionSource(ContextSelectionSource.LLM_SELECTOR)
                .selected(true)
                .included(false)
                .build();
        ContextSelectedFile included = ContextSelectedFile.builder()
                .path("src/B.java")
                .normalizedPath("src/B.java")
                .fileType(WorkspaceFileType.FILE)
                .selectionSource(ContextSelectionSource.SYSTEM_REQUIRED)
                .selected(true)
                .included(true)
                .build();
        ContextSnapshot snapshot = ContextSnapshot.builder()
                .status(ContextSnapshotStatus.COMPLETED)
                .renderSnapshot(ContextRenderSnapshot.builder()
                        .bufferText("buffer")
                        .bufferTextStored(true)
                        .build())
                .selectedFiles(List.of(selectedOnly, included))
                .preparationTrace(trace)
                .build();

        assertTrue(snapshot.completed());
        assertTrue(snapshot.replayable());
        assertTrue(snapshot.bufferStored());
        assertTrue(snapshot.hasWarnings());
        assertTrue(snapshot.hasErrors());
        assertEquals(2, snapshot.selectedFileCount());
        assertEquals(1, snapshot.includedFileCount());
    }

    @Test
    void shouldNotReplayWhenBufferIsNotStored() {
        // 聚合根的回放能力直接取决于 renderSnapshot 的安全存储事实。
        ContextSnapshot snapshot = ContextSnapshot.builder()
                .status(ContextSnapshotStatus.PARTIAL)
                .renderSnapshot(ContextRenderSnapshot.builder()
                        .bufferText("buffer")
                        .bufferTextStored(false)
                        .build())
                .build();

        assertFalse(snapshot.completed());
        assertFalse(snapshot.replayable());
        assertFalse(snapshot.bufferStored());
        assertEquals(0, snapshot.selectedFileCount());
        assertEquals(0, snapshot.includedFileCount());
    }
}
