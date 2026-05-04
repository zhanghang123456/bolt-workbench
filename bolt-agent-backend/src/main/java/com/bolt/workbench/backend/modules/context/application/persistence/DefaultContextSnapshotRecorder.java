package com.bolt.workbench.backend.modules.context.application.persistence;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 负责把 Context 结果映射为最小快照并落库，失败时仅记录日志用于降级排障。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DefaultContextSnapshotRecorder implements ContextSnapshotRecorder {

    private final ContextSnapshotRepository contextSnapshotRepository;
    private final ContextSelectedFileRepository contextSelectedFileRepository;
    private final DbTimeProvider dbTimeProvider;

    /**
     * 默认只保存 summary/buffer 与选中文件元数据，不保存完整文件内容。
     */
    @Override
    public Long record(
            ContextPreparationCommand command,
            ContextPreparationResult result,
            RequestContext requestContext,
            Long runId) {
        if (command == null || result == null) {
            return null;
        }
        try {
            OffsetDateTime now = dbTimeProvider.now();
            Long conversationId = parseConversationId(requestContext);
            int totalFileCount = command.getFiles() == null ? 0 : command.getFiles().size();
            int selectedFileCount = result.getSelectedFiles() == null ? 0 : result.getSelectedFiles().size();
            int lockedFileCount = countLockedFiles(command.getFiles());
            int ignoredFileCount = Math.max(totalFileCount - selectedFileCount - lockedFileCount, 0);
            Map<String, Object> usageMap = toUsageMap(result.getUsage());
            Map<String, Object> snapshotMap = toSnapshotMap(result, command, runId);

            ContextSnapshotRecord snapshot = contextSnapshotRepository.create(ContextSnapshotRecord.builder()
                    .runId(runId)
                    .conversationId(conversationId)
                    .summaryText(result.getGeneratedSummary())
                    .contextBufferText(result.getContextBuffer())
                    .selectedFileCount(selectedFileCount)
                    .totalFileCount(totalFileCount)
                    .ignoredFileCount(ignoredFileCount)
                    .lockedFileCount(lockedFileCount)
                    .usage(usageMap)
                    .snapshot(snapshotMap)
                    .createdAt(now)
                    .build());

            if (snapshot == null || snapshot.getId() == null) {
                return null;
            }
            if (selectedFileCount > 0) {
                contextSelectedFileRepository.createBatch(toSelectedFiles(snapshot.getId(), result.getSelectedFiles(), now));
            }
            return snapshot.getId();
        } catch (Exception ex) {
            log.warn(
                    "Failed to persist context snapshot, traceId={}, runId={}",
                    requestContext == null ? null : requestContext.getTraceId(),
                    runId,
                    ex);
            return null;
        }
    }

    private List<ContextSelectedFileRecord> toSelectedFiles(Long snapshotId, List<WorkspaceFile> selectedFiles, OffsetDateTime now) {
        List<ContextSelectedFileRecord> records = new ArrayList<>(selectedFiles.size());
        for (WorkspaceFile selectedFile : selectedFiles) {
            if (selectedFile == null || selectedFile.getPath() == null) {
                continue;
            }
            String relativePath = selectedFile.getPath().getRelativePath();
            String content = selectedFile.getContent();
            int charCount = content == null ? 0 : content.length();
            records.add(ContextSelectedFileRecord.builder()
                    .snapshotId(snapshotId)
                    .path(relativePath)
                    .fileType(selectedFile.getType() == null ? null : selectedFile.getType().name().toLowerCase())
                    .reason("selected")
                    .charCount(charCount)
                    .tokenEstimate(estimateTokenCount(charCount))
                    .contentHash(sha256(content == null ? "" : content))
                    .createdAt(now)
                    .build());
        }
        return records;
    }

    private Map<String, Object> toUsageMap(ContextUsage usage) {
        Map<String, Object> usageMap = new LinkedHashMap<>();
        usageMap.put("summary", toLlmUsageMap(usage == null ? null : usage.getSummaryUsage()));
        usageMap.put("fileSelection", toLlmUsageMap(usage == null ? null : usage.getFileSelectionUsage()));
        usageMap.put("total", toLlmUsageMap(usage == null ? null : usage.getTotalUsage()));
        return usageMap;
    }

    private Map<String, Object> toLlmUsageMap(LlmUsage usage) {
        if (usage == null) {
            return Map.of();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("inputTokens", usage.getInputTokens());
        map.put("outputTokens", usage.getOutputTokens());
        map.put("totalTokens", usage.getTotalTokens());
        return map;
    }

    private Map<String, Object> toSnapshotMap(ContextPreparationResult result, ContextPreparationCommand command, Long runId) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("enabled", result.isEnabled());
        snapshot.put("disabledReason", result.getMetadata() == null ? null : result.getMetadata().getDisabledReason());
        snapshot.put("selectedRelativePaths",
                result.getSelectedRelativePaths() == null ? List.of() : List.copyOf(result.getSelectedRelativePaths()));
        snapshot.put("maxContextFiles", command.getMaxContextFiles());
        snapshot.put("runIdMissing", runId == null);
        snapshot.put("storesFullFileContent", false);
        return snapshot;
    }

    private int countLockedFiles(Map<String, WorkspaceFileInputDto> files) {
        if (files == null || files.isEmpty()) {
            return 0;
        }
        int count = 0;
        for (WorkspaceFileInputDto file : files.values()) {
            if (file != null && (Boolean.TRUE.equals(file.getIsLocked())
                    || (file.getLockedByFolder() != null && !file.getLockedByFolder().isBlank()))) {
                count++;
            }
        }
        return count;
    }

    private int estimateTokenCount(int charCount) {
        if (charCount <= 0) {
            return 0;
        }
        return (charCount + 3) / 4;
    }

    private String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(content.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }

    private Long parseConversationId(RequestContext requestContext) {
        String conversationId = requestContext == null ? null : requestContext.getConversationId();
        if (conversationId == null || conversationId.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(conversationId);
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
