package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectAction;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionType;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltAction;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltArtifact;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 将 parser 产出的原始 artifact / action 进一步规范化为 canonical ProjectAction：
 * - 仅保留完整闭合的 action；partial action 静默跳过，等待后续增量。
 * - 不支持的类型（如 supabase）计入 rejected 并携带 UNSUPPORTED_ACTION_TYPE。
 * - 所有路径 / 字节 / 命令 / 配额校验都交 ProjectActionValidator。
 * - file action 默认 requiresApproval=false；shell/start 默认 true，保护用户。
 */
@Component
@RequiredArgsConstructor
public class ProjectActionNormalizer {

    private final ProjectActionValidator validator;

    public NormalizationResult normalize(List<ParsedBoltArtifact> artifacts) {
        if (artifacts == null || artifacts.isEmpty()) {
            return NormalizationResult.empty();
        }
        List<ProjectAction> accepted = new ArrayList<>();
        List<RejectedProjectAction> rejected = new ArrayList<>();
        int artifactCounter = 0;
        int fileCount = 0;
        long payloadBytes = 0L;

        for (ParsedBoltArtifact artifact : artifacts) {
            artifactCounter++;
            String artifactId = (artifact.getArtifactId() != null && !artifact.getArtifactId().isBlank())
                    ? artifact.getArtifactId()
                    : "artifact-" + artifactCounter;
            int actionCounter = 0;
            if (artifact.getActions() == null) {
                continue;
            }
            for (ParsedBoltAction action : artifact.getActions()) {
                actionCounter++;
                // 不完整 action 静默跳过，streaming 下一批会补齐
                if (!action.isComplete()) {
                    continue;
                }
                String rawType = action.getType() == null ? null : action.getType().trim();
                String actionRef = "action-" + actionCounter;
                ProjectActionType type = resolveType(rawType);
                if (type == null) {
                    rejected.add(buildRejection(artifactId, actionRef, rawType,
                            ProjectActionValidator.CODE_UNSUPPORTED_ACTION_TYPE,
                            "unsupported boltAction type"));
                    continue;
                }
                Map<String, String> attrs = action.getAttributes();
                switch (type) {
                    case FILE -> {
                        String filePath = attrs == null ? null : attrs.get("filepath");
                        String operation = attrs == null ? null : attrs.get("operation");
                        String content = stripWrappingNewlines(action.getContent());
                        ProjectAction candidate = ProjectAction.builder()
                                .artifactId(artifactId)
                                .actionId(actionRef)
                                .type(ProjectActionType.FILE)
                                .filePath(filePath)
                                .operation(operation == null || operation.isBlank() ? "write" : operation)
                                .content(content)
                                .requiresApproval(false)
                                .build();
                        ProjectActionValidationResult result = validator.validate(candidate);
                        if (result.isRejected()) {
                            rejected.add(buildRejection(artifactId, actionRef, rawType,
                                    result.getCode(), result.getMessage()));
                            continue;
                        }
                        long bytes = content == null ? 0L : content.getBytes(StandardCharsets.UTF_8).length;
                        ProjectActionValidationResult quota = validator.validateArtifactQuota(
                                fileCount + 1, payloadBytes + bytes);
                        if (quota.isRejected()) {
                            rejected.add(buildRejection(artifactId, actionRef, rawType,
                                    quota.getCode(), quota.getMessage()));
                            continue;
                        }
                        accepted.add(candidate);
                        fileCount += 1;
                        payloadBytes += bytes;
                    }
                    case SHELL, START -> {
                        String command = action.getContent() == null ? null : action.getContent().trim();
                        ProjectAction candidate = ProjectAction.builder()
                                .artifactId(artifactId)
                                .actionId(actionRef)
                                .type(type)
                                .command(command)
                                // 契约：shell/start 默认要求人工确认
                                .requiresApproval(true)
                                .build();
                        ProjectActionValidationResult result = validator.validate(candidate);
                        if (result.isRejected()) {
                            rejected.add(buildRejection(artifactId, actionRef, rawType,
                                    result.getCode(), result.getMessage()));
                            continue;
                        }
                        accepted.add(candidate);
                    }
                }
            }
        }
        return new NormalizationResult(accepted, rejected);
    }

    /**
     * 原始字符串 → 枚举；未知类型一律返回 null，由调用方记为拒绝。
     */
    private ProjectActionType resolveType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return switch (raw.toLowerCase(Locale.ROOT)) {
            case "file" -> ProjectActionType.FILE;
            case "shell" -> ProjectActionType.SHELL;
            case "start" -> ProjectActionType.START;
            default -> null;
        };
    }

    /**
     * 剧本化去除 file content 首尾的一个换行，避免写入文件多出空行。
     * 其他空白完全保留。
     */
    private String stripWrappingNewlines(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw;
        if (s.startsWith("\r\n")) {
            s = s.substring(2);
        } else if (s.startsWith("\n")) {
            s = s.substring(1);
        }
        if (s.endsWith("\r\n")) {
            s = s.substring(0, s.length() - 2);
        } else if (s.endsWith("\n")) {
            s = s.substring(0, s.length() - 1);
        }
        return s;
    }

    private RejectedProjectAction buildRejection(String artifactId, String actionRef, String rawType,
            String code, String message) {
        return RejectedProjectAction.builder()
                .artifactId(artifactId)
                .actionRef(actionRef)
                .rawType(rawType)
                .code(code)
                .message(message)
                .build();
    }
}
