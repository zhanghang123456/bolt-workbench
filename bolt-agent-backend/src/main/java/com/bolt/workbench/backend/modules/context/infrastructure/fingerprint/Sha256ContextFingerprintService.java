package com.bolt.workbench.backend.modules.context.infrastructure.fingerprint;

import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.fingerprint.ContextFingerprintService;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.IgnoredPathPolicy;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextInputFingerprint;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.springframework.stereotype.Service;

/**
 * 使用稳定 JSON 序列化和 SHA-256 生成 Context 输入指纹。
 */
@Service
public class Sha256ContextFingerprintService implements ContextFingerprintService {

    private final ObjectMapper objectMapper;
    private final IgnoredPathPolicy ignoredPathPolicy = new IgnoredPathPolicy();

    public Sha256ContextFingerprintService() {
        this.objectMapper = new ObjectMapper()
                .configure(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY, true)
                .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    }

    /**
     * 分维度计算 hash 后再计算 combinedHash，便于后续定位输入变化来源。
     */
    @Override
    public ContextInputFingerprint calculate(ContextPreparationCommand command) {
        ContextPreparationCommand safeCommand = command == null ? ContextPreparationCommand.builder().build() : command;
        String messagesHash = hash(canonicalMessages(safeCommand.getMessages()));
        String workspaceIndexHash = hash(canonicalWorkspaceIndex(safeCommand.getFiles()));
        String lockedFilesHash = hash(canonicalLockedFiles(safeCommand.getFiles()));
        String ignoredPathsHash = hash(canonicalIgnoredPaths(safeCommand.getFiles()));
        String modelSelectionHash = hash(canonicalModelSelection(safeCommand.getModelSelection(), safeCommand.getProviderName()));
        String runtimeOptionsHash = hash(canonicalRuntimeOptions(safeCommand));
        String combinedHash = hash(Map.of(
                "ignoredPathsHash", ignoredPathsHash,
                "lockedFilesHash", lockedFilesHash,
                "messagesHash", messagesHash,
                "modelSelectionHash", modelSelectionHash,
                "runtimeOptionsHash", runtimeOptionsHash,
                "workspaceIndexHash", workspaceIndexHash));

        return ContextInputFingerprint.builder()
                .messagesHash(messagesHash)
                .workspaceIndexHash(workspaceIndexHash)
                .lockedFilesHash(lockedFilesHash)
                .ignoredPathsHash(ignoredPathsHash)
                .modelSelectionHash(modelSelectionHash)
                .runtimeOptionsHash(runtimeOptionsHash)
                .combinedHash(combinedHash)
                .build();
    }

    private List<Map<String, Object>> canonicalMessages(List<ContextMessage> messages) {
        if (messages == null) {
            return List.of();
        }
        return messages.stream()
                .map(message -> {
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("id", message == null ? null : message.getId());
                    value.put("role", message == null || message.getRole() == null ? null : message.getRole().name());
                    value.put("content", message == null ? null : message.getContent());
                    value.put("annotations", message == null ? null : message.getAnnotations());
                    return value;
                })
                .toList();
    }

    /**
     * 文件索引只纳入元数据、长度与内容 hash，不把完整文件正文放入可持久化结构。
     */
    private List<Map<String, Object>> canonicalWorkspaceIndex(Map<String, WorkspaceFileInputDto> files) {
        return sortedFiles(files).entrySet().stream()
                .map(entry -> {
                    WorkspaceFileInputDto file = entry.getValue();
                    Map<String, Object> value = new LinkedHashMap<>();
                    value.put("path", normalizePath(entry.getKey()));
                    value.put("type", file == null ? null : file.getType());
                    value.put("binary", file == null ? null : file.getIsBinary());
                    value.put("locked", file == null ? null : file.getIsLocked());
                    value.put("lockedByFolder", file == null ? null : normalizePath(file.getLockedByFolder()));
                    value.put("contentHash", file == null ? null : hashText(file.getContent()));
                    value.put("charCount", file == null || file.getContent() == null ? 0 : file.getContent().length());
                    return value;
                })
                .toList();
    }

    /**
     * 锁定文件指纹按归一化路径排序，避免输入 map 顺序影响 hash。
     */
    private List<String> canonicalLockedFiles(Map<String, WorkspaceFileInputDto> files) {
        return sortedFiles(files).entrySet().stream()
                .filter(entry -> isLocked(entry.getValue()))
                .map(entry -> normalizePath(entry.getKey()))
                .toList();
    }

    /**
     * ignored path 指纹复用当前忽略规则，并仅记录归一化路径。
     */
    private List<String> canonicalIgnoredPaths(Map<String, WorkspaceFileInputDto> files) {
        return sortedFiles(files).keySet().stream()
                .map(this::normalizePath)
                .filter(ignoredPathPolicy::isIgnored)
                .toList();
    }

    /**
     * 模型选择维度只包含 provider/model 标识，不纳入 provider credential。
     */
    private Map<String, Object> canonicalModelSelection(ModelSelection modelSelection, String providerName) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("provider", modelSelection == null ? providerName : firstNonBlank(modelSelection.getProvider(), providerName));
        value.put("model", modelSelection == null ? null : modelSelection.getModel());
        return value;
    }

    /**
     * runtime options 只纳入影响 context 准备行为的字段，避免请求无关字段扰动指纹。
     */
    private Map<String, Object> canonicalRuntimeOptions(ContextPreparationCommand command) {
        LlmExecutionOptions options = command.getOptions();
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("contextOptimization", command.getContextOptimization());
        value.put("maxContextFiles", command.getMaxContextFiles());
        value.put("recentMessageWindow", command.getRecentMessageWindow());
        value.put("temperature", options == null ? null : options.getTemperature());
        value.put("maxTokens", options == null ? null : options.getMaxTokens());
        value.put("maxCompletionTokens", options == null ? null : options.getMaxCompletionTokens());
        value.put("reasoningModel", options == null ? null : options.getReasoningModel());
        return value;
    }

    /**
     * 所有文件输入先按归一化路径排序，保证同一 workspace 在不同 map 顺序下 hash 相同。
     */
    private Map<String, WorkspaceFileInputDto> sortedFiles(Map<String, WorkspaceFileInputDto> files) {
        if (files == null || files.isEmpty()) {
            return Map.of();
        }
        Map<String, WorkspaceFileInputDto> sorted = new TreeMap<>(Comparator.comparing(this::normalizePath));
        sorted.putAll(files);
        return sorted;
    }

    /**
     * 兼容旧前端锁定字段，任一锁定标记存在即视为 locked。
     */
    private boolean isLocked(WorkspaceFileInputDto file) {
        return file != null && (Boolean.TRUE.equals(file.getIsLocked()) || file.getLockedByFolder() != null);
    }

    /**
     * 优先使用结构化 provider，缺失时回退到 legacy providerName。
     */
    private String firstNonBlank(String first, String second) {
        return first == null || first.isBlank() ? second : first;
    }

    /**
     * 将路径统一为相对风格，避免 Windows 分隔符或前导斜杠影响排序。
     */
    private String normalizePath(String path) {
        if (path == null) {
            return null;
        }
        return path.replace('\\', '/').replaceAll("/{2,}", "/").replaceFirst("^/+", "");
    }

    /**
     * 对 canonical 结构做稳定 JSON 序列化后计算 SHA-256。
     */
    private String hash(Object value) {
        try {
            return hashText(objectMapper.writeValueAsString(value));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Context fingerprint serialization failed", exception);
        }
    }

    /**
     * 直接对文本计算 SHA-256，空值按空字符串处理以保持可重复。
     */
    private String hashText(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(Objects.toString(value, "").getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte item : hash) {
                builder.append(String.format("%02x", item));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
