package com.bolt.workbench.backend.modules.context.application.query;

import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotId;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 回放查询默认实现：聚合 snapshot 与 selected files，并提供安全过滤后的诊断视图。
 */
@Service
@RequiredArgsConstructor
public class DefaultContextSnapshotQueryService implements ContextSnapshotQueryService {

    private static final int MAX_CONVERSATION_LIMIT = 100;
    private static final Set<String> SENSITIVE_KEYWORDS = Set.of(
            "authorization", "cookie", "credential", "secret", "password", "apikey", "api_key");

    private final ContextSnapshotRepository snapshotRepository;
    private final ContextSelectedFileRepository selectedFileRepository;
    private final ChatRunRepository chatRunRepository;

    /**
     * 按 runId 查询主快照，优先使用 snapshot.run_id，缺失时回退到 chat_run.context_snapshot_id。
     */
    @Override
    public Optional<ContextSnapshotView> findByRunId(ChatRunId runId) {
        Long runIdValue = runId == null ? null : runId.asLong();
        if (runIdValue == null) {
            return Optional.empty();
        }
        List<ContextSnapshotRecord> byRunId = snapshotRepository.findByRunId(runIdValue);
        if (!byRunId.isEmpty()) {
            return buildView(byRunId.get(0));
        }
        Optional<ChatRunRecord> runRecord = chatRunRepository.findById(runIdValue);
        if (runRecord.isEmpty() || runRecord.get().getContextSnapshotId() == null) {
            return Optional.empty();
        }
        return snapshotRepository.findById(runRecord.get().getContextSnapshotId()).flatMap(this::buildView);
    }

    /**
     * 按 snapshotId 查询快照详情，返回安全过滤后的诊断信息。
     */
    @Override
    public Optional<ContextSnapshotView> findBySnapshotId(ContextSnapshotId snapshotId) {
        if (snapshotId == null || snapshotId.getValue() == null) {
            return Optional.empty();
        }
        return snapshotRepository.findById(snapshotId.getValue()).flatMap(this::buildView);
    }

    /**
     * 查询快照选中文件，并按 selectionRank/id 做稳定排序。
     */
    @Override
    public List<ContextSelectedFileView> findSelectedFiles(ContextSnapshotId snapshotId) {
        if (snapshotId == null || snapshotId.getValue() == null) {
            return List.of();
        }
        return selectedFileRepository.findBySnapshotId(snapshotId.getValue()).stream()
                .sorted(Comparator.comparing(ContextSelectedFileRecord::getSelectionRank, Comparator.nullsLast(Integer::compareTo))
                        .thenComparing(ContextSelectedFileRecord::getId, Comparator.nullsLast(Long::compareTo)))
                .map(this::toSelectedFileView)
                .toList();
    }

    /**
     * 按会话倒序查询最近快照，限制最大返回数量，避免排障查询过载。
     */
    @Override
    public List<ContextSnapshotView> findLatestByConversationId(ChatConversationId conversationId, int limit) {
        Long conversationIdValue = conversationId == null ? null : conversationId.asLong();
        if (conversationIdValue == null) {
            return List.of();
        }
        int safeLimit = Math.min(Math.max(limit, 1), MAX_CONVERSATION_LIMIT);
        return snapshotRepository.findLatestByConversationId(conversationIdValue, safeLimit).stream()
                .map(this::buildView)
                .flatMap(Optional::stream)
                .toList();
    }

    /**
     * 构建快照视图并补齐 selected/included/truncated 统计，默认不返回 buffer 正文。
     */
    private Optional<ContextSnapshotView> buildView(ContextSnapshotRecord snapshotRecord) {
        if (snapshotRecord == null || snapshotRecord.getId() == null) {
            return Optional.empty();
        }
        List<ContextSelectedFileView> files = findSelectedFiles(ContextSnapshotId.of(snapshotRecord.getId()));
        long includedCount = files.stream().filter(file -> Boolean.TRUE.equals(file.getIncluded())).count();
        long truncatedCount = files.stream().filter(file -> Boolean.TRUE.equals(file.getTruncated())).count();
        Map<String, Object> snapshotMetadata = asMap(snapshotRecord.getSnapshot());
        Map<String, Object> trace = sanitizeMap(asMap(snapshotMetadata.get("trace")));
        List<String> warnings = extractStringList(trace.get("warnings"));
        List<String> errors = extractStringList(trace.get("errors"));
        boolean summaryStored = snapshotRecord.getSummaryText() != null && !snapshotRecord.getSummaryText().isBlank();
        boolean bufferTextStored = Boolean.TRUE.equals(asBoolean(snapshotMetadata.get("bufferTextStored")));
        boolean bufferReplayable = bufferTextStored && snapshotRecord.getContextBufferText() != null
                && !snapshotRecord.getContextBufferText().isBlank();
        return Optional.of(ContextSnapshotView.builder()
                .snapshotId(snapshotRecord.getId())
                .runId(toStringId(snapshotRecord.getRunId()))
                .conversationId(toStringId(snapshotRecord.getConversationId()))
                .requestMessageId(asLong(snapshotMetadata.get("requestMessageId")))
                .assistantMessageId(asLong(snapshotMetadata.get("assistantMessageId")))
                .provider(asString(snapshotMetadata.get("provider")))
                .model(asString(snapshotMetadata.get("model")))
                .chatMode(asString(snapshotMetadata.get("chatMode")))
                .status(asString(snapshotMetadata.get("status")))
                .summaryStored(summaryStored)
                .summaryText(snapshotRecord.getSummaryText())
                .bufferTextStored(bufferTextStored)
                .bufferReplayable(bufferReplayable)
                .bufferHash(asString(snapshotMetadata.get("bufferHash")))
                .selectedFileCount(snapshotRecord.getSelectedFileCount())
                .includedFileCount((int) includedCount)
                .truncatedFileCount((int) truncatedCount)
                .files(files)
                .usage(sanitizeMap(asMap(snapshotRecord.getUsage())))
                .trace(trace)
                .warnings(warnings)
                .errors(errors)
                .fingerprint(buildFingerprint(snapshotMetadata))
                .summaryPromptTemplateId(asString(snapshotMetadata.get("summaryPromptTemplateId")))
                .summaryPromptTemplateVersion(asString(snapshotMetadata.get("summaryPromptTemplateVersion")))
                .selectorPromptTemplateId(asString(snapshotMetadata.get("selectorPromptTemplateId")))
                .selectorPromptTemplateVersion(asString(snapshotMetadata.get("selectorPromptTemplateVersion")))
                .contextPolicyVersion(asString(snapshotMetadata.get("contextPolicyVersion")))
                .createdAt(snapshotRecord.getCreatedAt())
                .build());
    }

    /**
     * 将 selected file 记录映射为查询视图，显式只暴露元数据不暴露正文。
     */
    private ContextSelectedFileView toSelectedFileView(ContextSelectedFileRecord fileRecord) {
        return ContextSelectedFileView.builder()
                .id(fileRecord.getId())
                .path(fileRecord.getPath())
                .normalizedPath(fileRecord.getNormalizedPath())
                .fileType(fileRecord.getFileType())
                .mimeType(fileRecord.getMimeType())
                .selectionSource(fileRecord.getSelectionSource())
                .selectionRank(fileRecord.getSelectionRank())
                .reason(fileRecord.getReason())
                .selected(fileRecord.getSelected())
                .included(fileRecord.getIncluded())
                .truncated(fileRecord.getTruncated())
                .truncationReason(fileRecord.getTruncationReason())
                .charCount(fileRecord.getCharCount())
                .tokenEstimate(fileRecord.getTokenEstimate())
                .contentHash(fileRecord.getContentHash())
                .metadata(sanitizeMap(asMap(fileRecord.getMetadata())))
                .createdAt(fileRecord.getCreatedAt())
                .build();
    }

    /**
     * 组装 fingerprint 视图，便于回放链路定位输入一致性问题。
     */
    private Map<String, Object> buildFingerprint(Map<String, Object> snapshotMetadata) {
        Map<String, Object> fingerprint = new LinkedHashMap<>();
        copyIfPresent(snapshotMetadata, fingerprint, "inputFingerprint");
        copyIfPresent(snapshotMetadata, fingerprint, "messagesHash");
        copyIfPresent(snapshotMetadata, fingerprint, "workspaceIndexHash");
        copyIfPresent(snapshotMetadata, fingerprint, "lockedFilesHash");
        copyIfPresent(snapshotMetadata, fingerprint, "ignoredPathsHash");
        copyIfPresent(snapshotMetadata, fingerprint, "modelSelectionHash");
        copyIfPresent(snapshotMetadata, fingerprint, "runtimeOptionsHash");
        return fingerprint;
    }

    /**
     * 对 trace/usage/metadata 做递归脱敏，避免泄露凭证或认证信息。
     */
    private Map<String, Object> sanitizeMap(Map<String, Object> input) {
        if (input == null || input.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : input.entrySet()) {
            if (isSensitiveKey(entry.getKey())) {
                continue;
            }
            Object value = entry.getValue();
            if (value instanceof Map<?, ?> nestedMap) {
                sanitized.put(entry.getKey(), sanitizeMap(castMap(nestedMap)));
                continue;
            }
            if (value instanceof List<?> list) {
                sanitized.put(entry.getKey(), sanitizeList(list));
                continue;
            }
            sanitized.put(entry.getKey(), value);
        }
        return sanitized;
    }

    /**
     * 递归处理列表元素中的 map，保持结构可读同时做同规则脱敏。
     */
    private List<Object> sanitizeList(List<?> input) {
        List<Object> sanitized = new ArrayList<>(input.size());
        for (Object item : input) {
            if (item instanceof Map<?, ?> nestedMap) {
                sanitized.add(sanitizeMap(castMap(nestedMap)));
                continue;
            }
            sanitized.add(item);
        }
        return sanitized;
    }

    /**
     * 从 trace 中提取字符串列表，非字符串元素会被忽略。
     */
    private List<String> extractStringList(Object rawList) {
        if (!(rawList instanceof List<?> list)) {
            return List.of();
        }
        return list.stream().filter(String.class::isInstance).map(String.class::cast).toList();
    }

    /**
     * 关键词匹配敏感字段名，兼容下划线和大小写写法。
     */
    private boolean isSensitiveKey(String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        String normalized = key.toLowerCase(Locale.ROOT);
        return SENSITIVE_KEYWORDS.stream().anyMatch(normalized::contains);
    }

    /**
     * Map 入参兜底转换，避免调用方重复判空和类型判断。
     */
    private Map<String, Object> asMap(Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return Map.of();
        }
        return castMap(map);
    }

    /**
     * 将未知泛型 map 转为 string-key map，忽略 null key。
     */
    private Map<String, Object> castMap(Map<?, ?> rawMap) {
        Map<String, Object> output = new LinkedHashMap<>();
        rawMap.forEach((key, value) -> {
            if (key != null) {
                output.put(String.valueOf(key), value);
            }
        });
        return output;
    }

    /**
     * 将快照里的 Number/String 统一映射为 Long，便于构建 view 字段。
     */
    private Long asLong(Object raw) {
        if (raw instanceof Number number) {
            return number.longValue();
        }
        if (raw instanceof String value && !value.isBlank()) {
            try {
                return Long.parseLong(value);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        return null;
    }

    /**
     * 将快照里的 Boolean/String 统一映射为布尔值。
     */
    private Boolean asBoolean(Object raw) {
        if (raw instanceof Boolean value) {
            return value;
        }
        if (raw instanceof String value && !value.isBlank()) {
            return Boolean.parseBoolean(value);
        }
        return null;
    }

    /**
     * 将对象安全转字符串，null 会保持为 null 以避免误导语义。
     */
    private String asString(Object raw) {
        return raw == null ? null : String.valueOf(raw);
    }

    /**
     * 复制非空字段到目标 map，避免 fingerprint 出现无意义 null 键值。
     */
    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        Object value = source.get(key);
        if (value != null && !(value instanceof String text && text.isBlank())) {
            target.put(key, value);
        }
    }

    /**
     * Long 主键统一转字符串输出，保持 query view 与 chat metadata 语义一致。
     */
    private String toStringId(Long id) {
        return Objects.toString(id, null);
    }
}

