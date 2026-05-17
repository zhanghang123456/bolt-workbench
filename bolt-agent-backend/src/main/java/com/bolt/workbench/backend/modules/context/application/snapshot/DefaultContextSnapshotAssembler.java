package com.bolt.workbench.backend.modules.context.application.snapshot;

import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer;
import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationStageRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextRenderSnapshot;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFile;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectionSource;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshot;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotMetadata;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotPolicy;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotStatus;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 聚合 ContextSnapshot 构建规则，集中处理状态、截断与存储策略。
 */
@Component
public class DefaultContextSnapshotAssembler implements ContextSnapshotAssembler {

    /**
     * 基于 policy 生成快照字段，确保 buffer 正文保存行为可控且可追踪。
     */
    @Override
    public ContextSnapshot assemble(ContextSnapshotBuildCommand command) {
        ContextSnapshotPolicy policy = command.getPolicy();
        String summary = truncate(command.getSummaryResult() == null ? null : command.getSummaryResult().getSummary(), policy == null ? null : policy.getMaxSummaryChars());
        String buffer = command.getContextBuffer() == null ? "" : command.getContextBuffer();
        String truncatedBuffer = truncate(buffer, policy == null ? null : policy.getMaxBufferChars());
        boolean bufferStored = policy != null && policy.isStoreBufferText();
        String storedBuffer = bufferStored ? truncatedBuffer : null;

        List<ContextSelectedFile> selectedFiles = toSelectedFiles(command.getFileSelectionResult());
        ContextSnapshotStatus status = resolveStatus(command.getPreparationCommand(), command.getTrace());
        ContextRenderSnapshot renderSnapshot = ContextRenderSnapshot.builder()
                .bufferText(storedBuffer)
                .bufferTextStored(bufferStored)
                .bufferCharCount(truncatedBuffer == null ? 0 : truncatedBuffer.length())
                .estimatedTokens(estimateTokenCount(truncatedBuffer))
                .summaryIncluded(summary != null && !summary.isBlank())
                .artifactContextIncluded(truncatedBuffer != null && !truncatedBuffer.isBlank())
                .includedFileCount((int) selectedFiles.stream().filter(ContextSelectedFile::isIncluded).count())
                .truncated(isTruncated(buffer, truncatedBuffer))
                .truncationReason(isTruncated(buffer, truncatedBuffer) ? "buffer-max-chars" : null)
                .bufferHash(sha256(truncatedBuffer))
                .build();

        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("ignoredPathPolicyVersion", emptyToNull(command.getIgnoredPathPolicyVersion()));
        attributes.put("lockedFilePolicyVersion", emptyToNull(command.getLockedFilePolicyVersion()));
        ContextSnapshotMetadata metadata = ContextSnapshotMetadata.builder()
                .totalFileCount(command.getPreparationCommand() == null || command.getPreparationCommand().getFiles() == null
                        ? 0
                        : command.getPreparationCommand().getFiles().size())
                .candidateFileCount(command.getPreparationCommand() == null || command.getPreparationCommand().getFiles() == null
                        ? 0
                        : command.getPreparationCommand().getFiles().size())
                .selectedFileCount(selectedFiles.size())
                .includedFileCount((int) selectedFiles.stream().filter(ContextSelectedFile::isIncluded).count())
                .ignoredFileCount(0)
                .lockedFileCount(command.getPreparationCommand() == null || command.getPreparationCommand().getLockedFiles() == null
                        ? 0
                        : command.getPreparationCommand().getLockedFiles().size())
                .summaryCharCount(summary == null ? 0 : summary.length())
                .contextCharCount(renderSnapshot.getBufferCharCount())
                .estimatedInputTokens(renderSnapshot.getEstimatedTokens())
                .summaryPromptTemplateId(command.getSummaryPromptTemplateId())
                .summaryPromptTemplateVersion(command.getSummaryPromptTemplateVersion())
                .selectorPromptTemplateId(command.getSelectorPromptTemplateId())
                .selectorPromptTemplateVersion(command.getSelectorPromptTemplateVersion())
                .contextPolicyVersion(command.getContextPolicyVersion())
                .attributes(attributes)
                .build();

        return ContextSnapshot.builder()
                .runId(command.getPreparationCommand() == null ? null : command.getPreparationCommand().getRunId())
                .conversationId(command.getPreparationCommand() == null ? null : command.getPreparationCommand().getConversationId())
                .requestMessageId(command.getPreparationCommand() == null ? null : command.getPreparationCommand().getRequestMessageId())
                .traceContext(command.getPreparationCommand() == null ? null : command.getPreparationCommand().getTraceContext())
                .modelSelection(command.getPreparationCommand() == null ? null : command.getPreparationCommand().getModelSelection())
                .chatMode(command.getPreparationCommand() == null ? null : command.getPreparationCommand().getChatMode())
                .status(status)
                .summary(summary)
                .renderSnapshot(renderSnapshot)
                .selectedFiles(selectedFiles)
                .usage(toUsageMap(command.getUsage()))
                .inputFingerprint(command.getFingerprint())
                .preparationTrace(command.getTrace())
                .metadata(metadata)
                .build();
    }

    /**
     * 从 snapshot 派生聊天链路需要的轻量字段，避免耦合 trace 与持久化结构。
     */
    @Override
    public ContextPreparationResult deriveResult(ContextSnapshot snapshot) {
        List<String> selectedPaths = snapshot == null || snapshot.getSelectedFiles() == null
                ? List.of()
                : snapshot.getSelectedFiles().stream().map(ContextSelectedFile::getPath).toList();
        String summary = snapshot == null ? null : snapshot.getSummary();
        ChatContextSummary chatContextSummary = new ChatContextSummary(summary, snapshot == null || snapshot.getRequestMessageId() == null
                ? null
                : snapshot.getRequestMessageId().getValue());
        ContextAnnotationSnapshot annotationSnapshot = new ContextAnnotationSnapshot(
                chatContextSummary,
                new CodeContextBuffer(selectedPaths));
        return ContextPreparationResult.builder()
                .enabled(snapshot != null && snapshot.getStatus() != ContextSnapshotStatus.SKIPPED)
                .snapshotId(snapshot == null || snapshot.getId() == null ? null : snapshot.getId().asString())
                .summary(summary)
                .contextBuffer(snapshot == null || snapshot.getRenderSnapshot() == null ? "" : snapshot.getRenderSnapshot().getBufferText())
                .selectedRelativePaths(selectedPaths)
                .annotationSnapshot(annotationSnapshot)
                .usage(ContextUsage.of(null, null))
                .build();
    }

    private List<ContextSelectedFile> toSelectedFiles(com.bolt.workbench.backend.modules.context.application.FileContextSelectionResult result) {
        if (result == null || result.getSelectedFiles() == null) {
            return List.of();
        }
        ContextSelectionSource selectionSource = result.getSelectionSource() == null
                ? ContextSelectionSource.LLM_SELECTOR
                : result.getSelectionSource();
        List<ContextSelectedFile> selectedFiles = new ArrayList<>();
        int rank = 0;
        for (WorkspaceFile selectedFile : result.getSelectedFiles()) {
            if (selectedFile == null || selectedFile.getPath() == null) {
                continue;
            }
            String content = selectedFile.getContent() == null ? "" : selectedFile.getContent();
            selectedFiles.add(ContextSelectedFile.builder()
                    .path(selectedFile.getPath().getRelativePath())
                    .normalizedPath(selectedFile.getPath().getRelativePath())
                    .fileType(selectedFile.getType())
                    .selectionSource(selectionSource)
                    .selectionRank(rank++)
                    .reason(selectionSource == ContextSelectionSource.HEURISTIC_FALLBACK ? "heuristic-fallback" : "selected")
                    .selected(true)
                    .included(true)
                    .truncated(false)
                    .charCount(content.length())
                    .estimatedTokens(estimateTokenCount(content))
                    .contentHash(sha256(content))
                    .build());
        }
        return selectedFiles;
    }

    private ContextSnapshotStatus resolveStatus(
            com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand command,
            com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationTrace trace) {
        if (command == null || command.getContextOptimization() == null || !command.getContextOptimization()) {
            return ContextSnapshotStatus.SKIPPED;
        }
        if (trace != null && trace.hasErrors()) {
            boolean summaryFailed = trace.getStages().stream()
                    .map(ContextPreparationStageRecord::getStage)
                    .anyMatch(stage -> stage.name().contains("SUMMARY_FAILED"));
            return summaryFailed ? ContextSnapshotStatus.PARTIAL : ContextSnapshotStatus.FAILED;
        }
        return ContextSnapshotStatus.COMPLETED;
    }

    private Map<String, Object> toUsageMap(ContextUsage usage) {
        if (usage == null || usage.getTotalUsage() == null) {
            return Map.of();
        }
        return Map.of(
                "inputTokens", usage.getTotalUsage().getInputTokens(),
                "outputTokens", usage.getTotalUsage().getOutputTokens(),
                "totalTokens", usage.getTotalUsage().getTotalTokens());
    }

    private int estimateTokenCount(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        return (text.length() + 3) / 4;
    }

    private String truncate(String content, Integer maxChars) {
        if (content == null || maxChars == null || maxChars <= 0 || content.length() <= maxChars) {
            return content;
        }
        return content.substring(0, maxChars);
    }

    private boolean isTruncated(String source, String truncated) {
        return source != null && truncated != null && source.length() > truncated.length();
    }

    private String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 not available", exception);
        }
    }

    private Object emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
