package com.bolt.workbench.backend.modules.context.application.query;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotId;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

class DefaultContextSnapshotQueryServiceTest {

    @Test
    /**
     * 验证 runId 直查为空时，会回退到 ChatRun 的 contextSnapshotId 再查询快照。
     */
    void shouldFallbackToChatRunContextSnapshotWhenRunIdQueryReturnsEmpty() {
        ContextSnapshotRepository snapshotRepository = Mockito.mock(ContextSnapshotRepository.class);
        ContextSelectedFileRepository selectedFileRepository = Mockito.mock(ContextSelectedFileRepository.class);
        ChatRunRepository chatRunRepository = Mockito.mock(ChatRunRepository.class);
        DefaultContextSnapshotQueryService service =
                new DefaultContextSnapshotQueryService(snapshotRepository, selectedFileRepository, chatRunRepository);
        when(snapshotRepository.findByRunId(1001L)).thenReturn(List.of());
        when(chatRunRepository.findById(1001L))
                .thenReturn(Optional.of(ChatRunRecord.builder().id(1001L).contextSnapshotId(3003L).build()));
        when(snapshotRepository.findById(3003L)).thenReturn(Optional.of(snapshotRecord(3003L, true)));
        when(selectedFileRepository.findBySnapshotId(3003L)).thenReturn(List.of());

        Optional<ContextSnapshotView> result = service.findByRunId(new ChatRunId("1001"));

        assertTrue(result.isPresent());
        assertEquals(3003L, result.get().getSnapshotId());
    }

    @Test
    /**
     * 验证 buffer 未存储时，回放标记必须为 false，避免伪造可回放状态。
     */
    void shouldReportBufferReplayableFalseWhenBufferNotStored() {
        ContextSnapshotRepository snapshotRepository = Mockito.mock(ContextSnapshotRepository.class);
        ContextSelectedFileRepository selectedFileRepository = Mockito.mock(ContextSelectedFileRepository.class);
        ChatRunRepository chatRunRepository = Mockito.mock(ChatRunRepository.class);
        DefaultContextSnapshotQueryService service =
                new DefaultContextSnapshotQueryService(snapshotRepository, selectedFileRepository, chatRunRepository);
        when(snapshotRepository.findById(2002L)).thenReturn(Optional.of(snapshotRecord(2002L, false)));
        when(selectedFileRepository.findBySnapshotId(2002L)).thenReturn(List.of());

        Optional<ContextSnapshotView> result = service.findBySnapshotId(ContextSnapshotId.of(2002L));

        assertTrue(result.isPresent());
        assertFalse(result.get().getBufferTextStored());
        assertFalse(result.get().getBufferReplayable());
    }

    @Test
    /**
     * 验证会话查询会限制最大条数，并且文件顺序按 rank/id 稳定输出。
     */
    void shouldClampConversationLimitAndSortSelectedFilesByRankAndId() {
        ContextSnapshotRepository snapshotRepository = Mockito.mock(ContextSnapshotRepository.class);
        ContextSelectedFileRepository selectedFileRepository = Mockito.mock(ContextSelectedFileRepository.class);
        ChatRunRepository chatRunRepository = Mockito.mock(ChatRunRepository.class);
        DefaultContextSnapshotQueryService service =
                new DefaultContextSnapshotQueryService(snapshotRepository, selectedFileRepository, chatRunRepository);
        when(snapshotRepository.findLatestByConversationId(eq(7001L), anyInt()))
                .thenReturn(List.of(snapshotRecord(9001L, true)));
        when(selectedFileRepository.findBySnapshotId(9001L)).thenReturn(List.of(
                selectedFile(2L, 2, "b.txt"),
                selectedFile(1L, 1, "a.txt"),
                selectedFile(3L, 2, "c.txt")));

        List<ContextSnapshotView> views = service.findLatestByConversationId(new ChatConversationId("7001"), 1000);

        verify(snapshotRepository).findLatestByConversationId(7001L, 100);
        assertEquals(1, views.size());
        assertEquals(List.of("a.txt", "b.txt", "c.txt"),
                views.get(0).getFiles().stream().map(ContextSelectedFileView::getPath).toList());
    }

    /**
     * 构造最小快照记录，覆盖 buffer 存储与回放语义分支。
     */
    private ContextSnapshotRecord snapshotRecord(Long snapshotId, boolean bufferStored) {
        return ContextSnapshotRecord.builder()
                .id(snapshotId)
                .runId(1001L)
                .conversationId(7001L)
                .summaryText("summary")
                .contextBufferText(bufferStored ? "<boltArtifact>...</boltArtifact>" : null)
                .selectedFileCount(3)
                .totalFileCount(12)
                .usage(Map.of("totalTokens", 300))
                .snapshot(Map.of(
                        "status", "COMPLETED",
                        "provider", "openai",
                        "model", "gpt-5",
                        "chatMode", "default",
                        "bufferTextStored", bufferStored,
                        "inputFingerprint", "fp-1"))
                .createdAt(OffsetDateTime.now())
                .build();
    }

    /**
     * 构造选中文件记录，验证 selectionRank/id 双键排序稳定性。
     */
    private ContextSelectedFileRecord selectedFile(Long id, Integer rank, String path) {
        return ContextSelectedFileRecord.builder()
                .id(id)
                .snapshotId(9001L)
                .path(path)
                .selectionRank(rank)
                .selected(true)
                .included(true)
                .truncated(false)
                .build();
    }
}
