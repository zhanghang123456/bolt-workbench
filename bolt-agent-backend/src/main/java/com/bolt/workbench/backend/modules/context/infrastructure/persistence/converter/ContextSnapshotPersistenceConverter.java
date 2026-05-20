package com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSelectedFilePo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSnapshotPo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 负责 ContextSnapshot 相关领域对象与 PO 转换。
 */
@Component
public class ContextSnapshotPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;
    private final CredentialRedactor credentialRedactor;

    public ContextSnapshotPersistenceConverter(JsonColumnMapper jsonColumnMapper) {
        this(jsonColumnMapper, new CredentialRedactor());
    }

    @Autowired
    public ContextSnapshotPersistenceConverter(JsonColumnMapper jsonColumnMapper, CredentialRedactor credentialRedactor) {
        this.jsonColumnMapper = jsonColumnMapper;
        this.credentialRedactor = credentialRedactor;
    }

    /**
     * 将快照记录映射到主表 PO，并从 snapshot 元数据中提取可检索列。
     */
    public AgentContextSnapshotPo toSnapshotPo(ContextSnapshotRecord record) {
        Map<String, Object> snapshot = credentialRedactor.sanitizeMap(record.getSnapshot() == null ? Map.of() : record.getSnapshot());
        return AgentContextSnapshotPo.builder()
                .id(record.getId())
                .runId(record.getRunId())
                .conversationId(record.getConversationId())
                .requestMessageId(asLong(snapshot.get("requestMessageId")))
                .assistantMessageId(asLong(snapshot.get("assistantMessageId")))
                .provider(asString(snapshot.get("provider")))
                .model(asString(snapshot.get("model")))
                .chatMode(asString(snapshot.get("chatMode")))
                .status(asString(snapshot.get("status")))
                .summaryText(record.getSummaryText())
                .contextBufferText(Boolean.TRUE.equals(asBoolean(snapshot.get("bufferTextStored"))) ? record.getContextBufferText() : null)
                .contextBufferStored(asBoolean(snapshot.get("bufferTextStored")))
                .contextBufferHash(asString(snapshot.get("bufferHash")))
                .selectedFileCount(record.getSelectedFileCount())
                .totalFileCount(record.getTotalFileCount())
                .candidateFileCount(asIntegerOrZero(snapshot.get("candidateFileCount")))
                .includedFileCount(asIntegerOrZero(snapshot.get("includedFileCount")))
                .ignoredFileCount(record.getIgnoredFileCount())
                .lockedFileCount(record.getLockedFileCount())
                .summaryCharCount(asIntegerOrZero(snapshot.get("summaryCharCount")))
                .contextCharCount(asIntegerOrZero(snapshot.get("contextCharCount")))
                .estimatedInputTokens(asIntegerOrZero(snapshot.get("estimatedInputTokens")))
                .messagesHash(asString(snapshot.get("messagesHash")))
                .workspaceIndexHash(asString(snapshot.get("workspaceIndexHash")))
                .lockedFilesHash(asString(snapshot.get("lockedFilesHash")))
                .ignoredPathsHash(asString(snapshot.get("ignoredPathsHash")))
                .modelSelectionHash(asString(snapshot.get("modelSelectionHash")))
                .runtimeOptionsHash(asString(snapshot.get("runtimeOptionsHash")))
                .inputFingerprint(asString(snapshot.get("inputFingerprint")))
                .summaryPromptTemplateId(asString(snapshot.get("summaryPromptTemplateId")))
                .summaryPromptTemplateVersion(asString(snapshot.get("summaryPromptTemplateVersion")))
                .selectorPromptTemplateId(asString(snapshot.get("selectorPromptTemplateId")))
                .selectorPromptTemplateVersion(asString(snapshot.get("selectorPromptTemplateVersion")))
                .contextPolicyVersion(asString(snapshot.get("contextPolicyVersion")))
                .summaryLatencyMs(asLong(snapshot.get("summaryLatencyMs")))
                .fileIndexLatencyMs(asLong(snapshot.get("fileIndexLatencyMs")))
                .fileSelectionLatencyMs(asLong(snapshot.get("fileSelectionLatencyMs")))
                .renderLatencyMs(asLong(snapshot.get("renderLatencyMs")))
                .totalLatencyMs(asLong(snapshot.get("totalLatencyMs")))
                .traceJson(jsonColumnMapper.toJson(asMap(snapshot.get("trace"))))
                .usageJson(jsonColumnMapper.toJson(credentialRedactor.sanitizeMap(record.getUsage())))
                .metadataJson(jsonColumnMapper.toJson(snapshot))
                .createdAt(record.getCreatedAt())
                .updatedAt(record.getCreatedAt())
                .build();
    }

    /**
     * 将主表 PO 还原为快照记录，并把可检索列回填到 snapshot 扩展字段中。
     */
    public ContextSnapshotRecord toSnapshotRecord(AgentContextSnapshotPo po) {
        Map<String, Object> snapshot = new LinkedHashMap<>(jsonColumnMapper.toMap(po.getMetadataJson()));
        snapshot.putIfAbsent("requestMessageId", po.getRequestMessageId());
        snapshot.putIfAbsent("assistantMessageId", po.getAssistantMessageId());
        snapshot.putIfAbsent("provider", po.getProvider());
        snapshot.putIfAbsent("model", po.getModel());
        snapshot.putIfAbsent("chatMode", po.getChatMode());
        snapshot.putIfAbsent("status", po.getStatus());
        snapshot.putIfAbsent("bufferTextStored", po.getContextBufferStored());
        snapshot.putIfAbsent("bufferHash", po.getContextBufferHash());
        snapshot.putIfAbsent("candidateFileCount", po.getCandidateFileCount());
        snapshot.putIfAbsent("includedFileCount", po.getIncludedFileCount());
        snapshot.putIfAbsent("summaryCharCount", po.getSummaryCharCount());
        snapshot.putIfAbsent("contextCharCount", po.getContextCharCount());
        snapshot.putIfAbsent("estimatedInputTokens", po.getEstimatedInputTokens());
        snapshot.putIfAbsent("messagesHash", po.getMessagesHash());
        snapshot.putIfAbsent("workspaceIndexHash", po.getWorkspaceIndexHash());
        snapshot.putIfAbsent("lockedFilesHash", po.getLockedFilesHash());
        snapshot.putIfAbsent("ignoredPathsHash", po.getIgnoredPathsHash());
        snapshot.putIfAbsent("modelSelectionHash", po.getModelSelectionHash());
        snapshot.putIfAbsent("runtimeOptionsHash", po.getRuntimeOptionsHash());
        snapshot.putIfAbsent("inputFingerprint", po.getInputFingerprint());
        snapshot.putIfAbsent("summaryPromptTemplateId", po.getSummaryPromptTemplateId());
        snapshot.putIfAbsent("summaryPromptTemplateVersion", po.getSummaryPromptTemplateVersion());
        snapshot.putIfAbsent("selectorPromptTemplateId", po.getSelectorPromptTemplateId());
        snapshot.putIfAbsent("selectorPromptTemplateVersion", po.getSelectorPromptTemplateVersion());
        snapshot.putIfAbsent("contextPolicyVersion", po.getContextPolicyVersion());
        snapshot.putIfAbsent("summaryLatencyMs", po.getSummaryLatencyMs());
        snapshot.putIfAbsent("fileIndexLatencyMs", po.getFileIndexLatencyMs());
        snapshot.putIfAbsent("fileSelectionLatencyMs", po.getFileSelectionLatencyMs());
        snapshot.putIfAbsent("renderLatencyMs", po.getRenderLatencyMs());
        snapshot.putIfAbsent("totalLatencyMs", po.getTotalLatencyMs());
        snapshot.putIfAbsent("trace", jsonColumnMapper.toMap(po.getTraceJson()));
        return ContextSnapshotRecord.builder()
                .id(po.getId())
                .runId(po.getRunId())
                .conversationId(po.getConversationId())
                .summaryText(po.getSummaryText())
                .contextBufferText(Boolean.TRUE.equals(po.getContextBufferStored()) ? po.getContextBufferText() : null)
                .selectedFileCount(po.getSelectedFileCount())
                .totalFileCount(po.getTotalFileCount())
                .ignoredFileCount(po.getIgnoredFileCount())
                .lockedFileCount(po.getLockedFileCount())
                .usage(jsonColumnMapper.toMap(po.getUsageJson()))
                .snapshot(snapshot)
                .createdAt(po.getCreatedAt())
                .build();
    }

    /**
     * 将选中文件记录映射到 PO，默认不落正文，仅落元数据和选择状态。
     */
    public AgentContextSelectedFilePo toSelectedFilePo(ContextSelectedFileRecord record) {
        return AgentContextSelectedFilePo.builder()
                .id(record.getId())
                .snapshotId(record.getSnapshotId())
                .runId(record.getRunId())
                .conversationId(record.getConversationId())
                .path(record.getPath())
                .normalizedPath(record.getNormalizedPath() == null ? record.getPath() : record.getNormalizedPath())
                .fileType(record.getFileType())
                .mimeType(record.getMimeType())
                .selectionSource(record.getSelectionSource() == null ? "LLM_SELECTOR" : record.getSelectionSource())
                .selectionRank(record.getSelectionRank())
                .reason(record.getReason())
                .selected(record.getSelected() == null ? Boolean.TRUE : record.getSelected())
                .included(record.getIncluded() == null ? Boolean.TRUE : record.getIncluded())
                .truncated(record.getTruncated() == null ? Boolean.FALSE : record.getTruncated())
                .truncationReason(record.getTruncationReason())
                .charCount(record.getCharCount())
                .estimatedTokens(record.getTokenEstimate())
                .contentHash(record.getContentHash())
                .metadataJson(jsonColumnMapper.toJson(credentialRedactor.sanitizeMap(record.getMetadata())))
                .createdAt(record.getCreatedAt())
                .build();
    }

    /**
     * 从 PO 还原选中文件记录，确保 selected/included/truncated 语义稳定。
     */
    public ContextSelectedFileRecord toSelectedFileRecord(AgentContextSelectedFilePo po) {
        return ContextSelectedFileRecord.builder()
                .id(po.getId())
                .snapshotId(po.getSnapshotId())
                .runId(po.getRunId())
                .conversationId(po.getConversationId())
                .path(po.getPath())
                .normalizedPath(po.getNormalizedPath())
                .fileType(po.getFileType())
                .mimeType(po.getMimeType())
                .selectionSource(po.getSelectionSource())
                .selectionRank(po.getSelectionRank())
                .reason(po.getReason())
                .selected(po.getSelected())
                .included(po.getIncluded())
                .truncated(po.getTruncated())
                .truncationReason(po.getTruncationReason())
                .charCount(po.getCharCount())
                .tokenEstimate(po.getEstimatedTokens())
                .contentHash(po.getContentHash())
                .metadata(jsonColumnMapper.toMap(po.getMetadataJson()))
                .createdAt(po.getCreatedAt())
                .build();
    }

    /**
     * 将 trace/snapshot 中的嵌套对象安全转为可序列化 Map。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> map ? new LinkedHashMap<>((Map<String, Object>) map) : Map.of();
    }

    /**
     * 将对象安全转为字符串，避免调用方重复判空。
     */
    private String asString(Object raw) {
        return raw == null ? null : String.valueOf(raw);
    }

    /**
     * 兼容 Number/String 两种输入，统一转为整型。
     */
    private Integer asInteger(Object raw) {
        if (raw instanceof Number number) {
            return number.intValue();
        }
        if (raw instanceof String value && !value.isBlank()) {
            try {
                return Integer.parseInt(value);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * NOT NULL 计数字段按 0 兜底，避免诊断字段缺失导致快照事实整行丢失。
     */
    private Integer asIntegerOrZero(Object raw) {
        Integer value = asInteger(raw);
        return value == null ? 0 : value;
    }

    /**
     * 兼容 Number/String 两种输入，统一转为长整型。
     */
    private Long asLong(Object raw) {
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof String value && !value.isBlank()) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    /**
     * 兼容 Boolean/String 两种输入，统一转为布尔值。
     */
    private Boolean asBoolean(Object raw) {
        if (raw instanceof Boolean flag) {
            return flag;
        }
        if (raw instanceof String value && !value.isBlank()) {
            return Boolean.parseBoolean(value);
        }
        return null;
    }
}
