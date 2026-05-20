package com.bolt.workbench.backend.modules.context.application.persistence;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.ContextUsage;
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
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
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
                contextSelectedFileRepository.createBatch(toSelectedFiles(created.getId(), snapshot, now));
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
        Long effectiveRunId = resolveRunId(command, runId);
        Long conversationId = command == null || command.getConversationId() == null
                ? null
                : command.getConversationId().asLong();
        Long requestMessageId = command == null || command.getRequestMessageId() == null
                ? null
                : command.getRequestMessageId().asLong();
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
                .runId(ChatRunId.fromLong(effectiveRunId))
                .conversationId(ChatConversationId.fromLong(conversationId))
                .requestMessageId(ChatMessageId.fromLong(requestMessageId))
                .traceContext(resolveTraceContext(command, requestContext))
                .modelSelection(command == null ? null : command.getModelSelection())
                .chatMode(command == null ? null : command.getChatMode())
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
                        .candidateFileCount(command == null || command.getFiles() == null ? 0 : command.getFiles().size())
                        .selectedFileCount(selectedFiles.size())
                        .includedFileCount(selectedFiles.size())
                        .summaryCharCount(result.getSummary() == null ? 0 : result.getSummary().length())
                        .contextCharCount(result.getContextBuffer() == null ? 0 : result.getContextBuffer().length())
                        .estimatedInputTokens(result.getContextBuffer() == null ? 0 : (result.getContextBuffer().length() + 3) / 4)
                        .build())
                .usage(toUsageMap(result.getUsage()))
                .build();
        return record(snapshot);
    }

    /**
     * selected file 仅保存元数据，不保存全文内容。
     */
    private List<ContextSelectedFileRecord> toSelectedFiles(Long snapshotId, ContextSnapshot snapshot, OffsetDateTime now) {
        List<ContextSelectedFile> selectedFiles = snapshot.getSelectedFiles();
        Long runId = snapshot.getRunId() == null ? null : snapshot.getRunId().asLong();
        Long conversationId = snapshot.getConversationId() == null ? null : snapshot.getConversationId().asLong();
        List<ContextSelectedFileRecord> records = new ArrayList<>(selectedFiles.size());
        for (ContextSelectedFile selectedFile : selectedFiles) {
            if (selectedFile == null || selectedFile.getPath() == null) {
                continue;
            }
            records.add(ContextSelectedFileRecord.builder()
                    .snapshotId(snapshotId)
                    .runId(runId)
                    .conversationId(conversationId)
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
        metadata.put("requestMessageId", snapshot.getRequestMessageId() == null ? null : snapshot.getRequestMessageId().asLong());
        metadata.put("assistantMessageId", snapshot.getAssistantMessageId() == null ? null : snapshot.getAssistantMessageId().asLong());
        metadata.put("provider", snapshot.getModelSelection() == null ? null : snapshot.getModelSelection().getProvider());
        metadata.put("model", snapshot.getModelSelection() == null ? null : snapshot.getModelSelection().getModel());
        metadata.put("chatMode", snapshot.getChatMode());
        metadata.put("bufferTextStored", snapshot.getRenderSnapshot() != null && snapshot.getRenderSnapshot().isBufferTextStored());
        metadata.put("bufferHash", snapshot.getRenderSnapshot() == null ? null : snapshot.getRenderSnapshot().getBufferHash());
        metadata.put("candidateFileCount", safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getCandidateFileCount()));
        metadata.put("includedFileCount", safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getIncludedFileCount()));
        metadata.put("summaryCharCount", safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSummaryCharCount()));
        metadata.put("contextCharCount", safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getContextCharCount()));
        metadata.put("estimatedInputTokens", safeInteger(snapshot.getMetadata() == null ? null : snapshot.getMetadata().getEstimatedInputTokens()));
        metadata.put("messagesHash", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getMessagesHash());
        metadata.put("workspaceIndexHash", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getWorkspaceIndexHash());
        metadata.put("lockedFilesHash", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getLockedFilesHash());
        metadata.put("ignoredPathsHash", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getIgnoredPathsHash());
        metadata.put("modelSelectionHash", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getModelSelectionHash());
        metadata.put("runtimeOptionsHash", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getRuntimeOptionsHash());
        metadata.put("inputFingerprint", snapshot.getInputFingerprint() == null ? null : snapshot.getInputFingerprint().getCombinedHash());
        metadata.put("summaryPromptTemplateId", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSummaryPromptTemplateId());
        metadata.put("contextPolicyVersion", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getContextPolicyVersion());
        metadata.put("summaryPromptTemplateVersion", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSummaryPromptTemplateVersion());
        metadata.put("selectorPromptTemplateId", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSelectorPromptTemplateId());
        metadata.put("selectorPromptTemplateVersion", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSelectorPromptTemplateVersion());
        metadata.put("summaryLatencyMs", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getSummaryLatencyMs());
        metadata.put("fileIndexLatencyMs", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getFileIndexLatencyMs());
        metadata.put("fileSelectionLatencyMs", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getFileSelectionLatencyMs());
        metadata.put("renderLatencyMs", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getRenderLatencyMs());
        metadata.put("totalLatencyMs", snapshot.getMetadata() == null ? null : snapshot.getMetadata().getTotalLatencyMs());
        metadata.put("storesFullFileContent", false);
        return metadata;
    }

    /**
     * 旧兼容入口优先使用 command 中的 runId；旧调用未补齐时再用显式参数兜底。
     */
    private Long resolveRunId(ContextPreparationCommand command, Long fallbackRunId) {
        Long commandRunId = command == null || command.getRunId() == null ? null : command.getRunId().asLong();
        return commandRunId == null ? fallbackRunId : commandRunId;
    }

    /**
     * trace 优先使用 Context command 中的显式值，旧调用缺失时回落到 RequestContext。
     */
    private String resolveTraceContext(ContextPreparationCommand command, RequestContext requestContext) {
        if (command != null && command.getTraceContext() != null && !command.getTraceContext().isBlank()) {
            return command.getTraceContext();
        }
        return requestContext == null ? null : requestContext.getTraceId();
    }

    /**
     * 将 ContextUsage 展开为 JSON 友好的诊断结构，保持 token 统计为数值字段。
     */
    private Map<String, Object> toUsageMap(ContextUsage usage) {
        if (usage == null) {
            return Map.of();
        }
        Map<String, Object> values = new LinkedHashMap<>();
        putUsage(values, "summaryUsage", usage.getSummaryUsage());
        putUsage(values, "fileSelectionUsage", usage.getFileSelectionUsage());
        putUsage(values, "totalUsage", usage.getTotalUsage());
        putIfPresent(values, "messageCount", usage.getMessageCount());
        putIfPresent(values, "workspaceFileCount", usage.getWorkspaceFileCount());
        putIfPresent(values, "candidateFileCount", usage.getCandidateFileCount());
        putIfPresent(values, "selectedFileCount", usage.getSelectedFileCount());
        putIfPresent(values, "includedFileCount", usage.getIncludedFileCount());
        putIfPresent(values, "ignoredFileCount", usage.getIgnoredFileCount());
        putIfPresent(values, "lockedFileCount", usage.getLockedFileCount());
        return values;
    }

    /**
     * 子阶段 usage 使用稳定 key 输出，供后续查询端解释 summary/selection 成本。
     */
    private void putUsage(Map<String, Object> values, String key, LlmUsage usage) {
        if (usage == null) {
            return;
        }
        values.put(key, Map.of(
                "inputTokens", safeInteger(usage.getInputTokens()),
                "outputTokens", safeInteger(usage.getOutputTokens()),
                "totalTokens", safeInteger(usage.getTotalTokens())));
    }

    /**
     * 只写入非空扩展字段，避免 JSON 中混入大量无意义 null。
     */
    private void putIfPresent(Map<String, Object> values, String key, Object value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    private int safeInteger(Integer value) {
        return value == null ? 0 : value;
    }
}
