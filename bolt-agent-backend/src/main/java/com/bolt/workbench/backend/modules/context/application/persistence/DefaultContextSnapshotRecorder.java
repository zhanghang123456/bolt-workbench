package com.bolt.workbench.backend.modules.context.application.persistence;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextRenderSnapshot;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFile;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshot;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotMetadata;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotStatus;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 将 ContextSnapshot 落库为最小快照事实，失败时只做降级日志。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DefaultContextSnapshotRecorder implements ContextSnapshotRecorder {

    private final ContextSnapshotRepository contextSnapshotRepository;
    private final ContextSelectedFileRepository contextSelectedFileRepository;
    private final DbTimeProvider dbTimeProvider;

    /**
     * 按 snapshot 事实写入主表与 selected file 表，不反向读取 Result/DTO。
     */
    @Override
    public Long record(ContextSnapshot snapshot) {
        if (snapshot == null) {
            return null;
        }
        try {
            OffsetDateTime now = dbTimeProvider.now();
            ContextSnapshotRecord created = contextSnapshotRepository.create(ContextSnapshotRecord.builder()
                    .runId(snapshot.getRunId() == null ? null : snapshot.getRunId().asLong())
                    .conversationId(snapshot.getConversationId() == null ? null : snapshot.getConversationId().asLong())
                    .summaryText(snapshot.getSummary())
                    .contextBufferText(snapshot.getRenderSnapshot() == null ? null : snapshot.getRenderSnapshot().getBufferText())
                    .selectedFileCount(snapshot.selectedFileCount())
                    .totalFileCount(safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getTotalFileCount()))
                    .ignoredFileCount(safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getIgnoredFileCount()))
                    .lockedFileCount(safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getLockedFileCount()))
                    .usage(new LinkedHashMap<>(snapshot.getUsage() == null ? Map.of() : snapshot.getUsage()))
                    .snapshot(toSnapshotMap(snapshot))
                    .createdAt(now)
                    .build());
            if (created == null || created.getId() == null) {
                return null;
            }
            if (snapshot.getSelectedFiles() != null && !snapshot.getSelectedFiles().isEmpty()) {
                contextSelectedFileRepository.createBatch(toSelectedFiles(created.getId(), snapshot.getSelectedFiles(), now));
            }
            return created.getId();
        } catch (Exception ex) {
            log.warn("Failed to persist context snapshot, traceContext={}", snapshot.getTraceContext(), ex);
            return null;
        }
    }

    /**
     * 兼容旧入口：先映射到 ContextSnapshot，再复用新 record(snapshot) 逻辑。
     */
    @Override
    public Long record(
            ContextPreparationCommand command,
            ContextPreparationResult result,
            RequestContext requestContext,
            Long runId) {
        if (result == null) {
            return null;
        }
        List<ContextSelectedFile> selectedFiles = (result.getSelectedFiles() == null ? List.<com.bolt.workbench.backend.modules.context.domain.WorkspaceFile>of() : result.getSelectedFiles())
                .stream()
                .filter(file -> file != null && file.getPath() != null)
                .map(file -> ContextSelectedFile.builder()
                        .path(file.getPath().getRelativePath())
                        .normalizedPath(file.getPath().getRelativePath())
                        .fileType(file.getType())
                        .selectionSource(ContextSelectionSource.LLM_SELECTOR)
                        .reason("selected")
                        .selected(true)
                        .included(true)
                        .charCount(file.getContent() == null ? 0 : file.getContent().length())
                        .estimatedTokens(file.getContent() == null ? 0 : (file.getContent().length() + 3) / 4)
                        .contentHash(null)
                        .build())
                .toList();
        ContextSnapshot snapshot = ContextSnapshot.builder()
                .summary(result.getSummary())
                .renderSnapshot(ContextRenderSnapshot.builder()
                        .bufferText(result.getContextBuffer())
                        .bufferTextStored(result.getContextBuffer() != null)
                        .bufferCharCount(result.getContextBuffer() == null ? 0 : result.getContextBuffer().length())
                        .estimatedTokens(result.getContextBuffer() == null ? 0 : (result.getContextBuffer().length() + 3) / 4)
                        .build())
                .selectedFiles(selectedFiles)
                .status(result.isEnabled() ? ContextSnapshotStatus.COMPLETED : ContextSnapshotStatus.SKIPPED)
                .metadata(ContextSnapshotMetadata.builder()
                        .totalFileCount(command == null || command.getFiles() == null ? 0 : command.getFiles().size())
                        .selectedFileCount(selectedFiles.size())
                        .build())
                .traceContext(requestContext == null ? null : requestContext.getTraceId())
                .build();
        return record(snapshot);
    }

    /**
     * selected file 仅保存元数据，不保存全文内容。
     */
    private List<ContextSelectedFileRecord> toSelectedFiles(Long snapshotId, List<ContextSelectedFile> selectedFiles, OffsetDateTime now) {
        List<ContextSelectedFileRecord> records = new ArrayList<>(selectedFiles.size());
        for (ContextSelectedFile selectedFile : selectedFiles) {
            if (selectedFile == null || selectedFile.getPath() == null) {
                continue;
            }
            records.add(ContextSelectedFileRecord.builder()
                    .snapshotId(snapshotId)
                    .path(selectedFile.getPath())
                    .fileType(selectedFile.getFileType() == null ? null : selectedFile.getFileType().name().toLowerCase())
                    .reason(selectedFile.getReason())
                    .charCount(selectedFile.getCharCount())
                    .tokenEstimate(selectedFile.getEstimatedTokens())
                    .contentHash(selectedFile.getContentHash())
                    .createdAt(now)
                    .build());
        }
        return records;
    }

    private Map<String, Object> toSnapshotMap(ContextSnapshot snapshot) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("status", snapshot.getStatus() == null ? null : snapshot.getStatus().name());
        metadata.put("bufferTextStored", snapshot.getRenderSnapshot() != null && snapshot.getRenderSnapshot().isBufferTextStored());
        metadata.put("contextPolicyVersion", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getContextPolicyVersion());
        metadata.put("summaryPromptTemplateVersion", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSummaryPromptTemplateVersion());
        metadata.put("selectorPromptTemplateVersion", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSelectorPromptTemplateVersion());
        metadata.put("storesFullFileContent", false);
        return metadata;
    }

    private int safeInteger(Integer value) {
        return value == null ? 0 : value;
    }
}
