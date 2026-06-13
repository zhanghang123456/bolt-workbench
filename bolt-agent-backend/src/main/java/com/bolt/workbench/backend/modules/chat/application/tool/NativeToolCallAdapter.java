package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionPathNormalizationResult;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.application.tool.ProjectRunCommandNormalizer.RunCommandNormalization;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * T07 第三阶段第一环：将 LLM 返回的单个 native tool-call 归一为 ProjectAction v1 事件序列。
 * 与旧文本协议解耦：native tool-call 同样走 ProjectActionValidator 和结构化事件 mapper。
 * 任何被拒绝的参数只能产出 action.error，不得下发文件写入或命令动作。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class NativeToolCallAdapter {

    public static final String DEFAULT_PROJECT_ROOT = ProjectRunCommandNormalizer.DEFAULT_PROJECT_ROOT;
    public static final String CODE_COMMAND_EMPTY_AFTER_NORMALIZATION =
            ProjectRunCommandNormalizer.CODE_COMMAND_EMPTY_AFTER_NORMALIZATION;
    public static final String CODE_COMMAND_CWD_TRAVERSAL = ProjectRunCommandNormalizer.CODE_COMMAND_CWD_TRAVERSAL;
    public static final String CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN =
            ProjectRunCommandNormalizer.CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN;
    public static final String CODE_COMMAND_CWD_INVALID = ProjectRunCommandNormalizer.CODE_COMMAND_CWD_INVALID;

    private final ProjectActionValidator validator;
    private final ProjectActionStreamEventMapper eventMapper;
    private final ObjectMapper objectMapper;

    /**
     * 将单个 native tool-call 转为 ProjectActionEventDto 序列。
     * 返回的事件 sequence 从 sequenceStart 起单调递增；artifact 生命周期事件由上游统一发起，本适配器不负责。
     */
    public List<ProjectActionEventDto> convert(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequenceStart,
            String toolName,
            String argumentsJson) {
        if (toolName == null || toolName.isBlank()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    ProjectActionValidator.CODE_UNSUPPORTED_ACTION_TYPE,
                    "tool name is missing"));
        }
        JsonNode arguments;
        try {
            arguments = parseArguments(argumentsJson);
        } catch (IllegalArgumentException ex) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    ex.getMessage()));
        }
        switch (toolName) {
            case ProjectActionToolDescriptors.PROJECT_WRITE_FILE -> {
                return convertWriteFile(traceId, runId, artifactId, actionId, sequenceStart, arguments);
            }
            case ProjectActionToolDescriptors.PROJECT_RUN_COMMAND -> {
                return convertRunCommand(traceId, runId, artifactId, actionId, sequenceStart, arguments);
            }
            default -> {
                return Collections.singletonList(eventMapper.actionError(
                        traceId, runId, artifactId, actionId, sequenceStart,
                        ProjectActionValidator.CODE_UNSUPPORTED_ACTION_TYPE,
                        "unsupported native tool: " + toolName));
            }
        }
    }

    /**
     * project_write_file 参数路径：路径与内容均需过 validator；通过后发 file.open / file.delta / file.close。
     * delta 仅在内容非空时下发，避免前端收到空增量。
     */
    private List<ProjectActionEventDto> convertWriteFile(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequenceStart,
            JsonNode arguments) {
        String filePath = textOrNull(arguments, "filePath");
        ProjectActionPathNormalizationResult pathResult = validator.normalizeFilePath(filePath);
        if (pathResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    pathResult.getErrorCode(), pathResult.getErrorMessage()));
        }
        String normalizedFilePath = pathResult.getNormalizedFilePath();
        logNormalizedPathIfNeeded(traceId, runId, artifactId, actionId, filePath, normalizedFilePath);
        String content = textOrNull(arguments, "content");
        if (content == null) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "project_write_file content is required"));
        }
        ProjectActionValidationResult contentResult = validator.validateFileContent(content);
        if (contentResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    contentResult.getCode(), contentResult.getMessage()));
        }
        long byteLength = content.getBytes(StandardCharsets.UTF_8).length;
        List<ProjectActionEventDto> events = new ArrayList<>(3);
        int seq = sequenceStart;
        events.add(eventMapper.event(traceId, runId, artifactId, actionId, seq++, "file.open",
                normalizedFilePayload(normalizedFilePath)));
        if (!content.isEmpty()) {
            Map<String, Object> deltaPayload = normalizedFilePayload(normalizedFilePath);
            deltaPayload.put("contentDelta", content);
            events.add(eventMapper.event(traceId, runId, artifactId, actionId, seq++, "file.delta", deltaPayload));
        }
        Map<String, Object> closePayload = normalizedFilePayload(normalizedFilePath);
        closePayload.put("byteLength", byteLength);
        events.add(eventMapper.event(traceId, runId, artifactId, actionId, seq, "file.close", closePayload));
        return events;
    }

    /**
     * project_run_command 参数路径：命令需过 validator；通过后仅产出 shell.action（默认要人工确认）。
     * 这里尚未区分 shell vs start，后续如需扩展为独立 native tool name 再拆分策略。
     */
    private List<ProjectActionEventDto> convertRunCommand(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequenceStart,
            JsonNode arguments) {
        String command = textOrNull(arguments, "command");
        ProjectActionValidationResult commandResult = validator.validateCommand(command);
        if (commandResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    commandResult.getCode(), commandResult.getMessage()));
        }
        RunCommandNormalization normalization = ProjectRunCommandNormalizer.normalize(command);
        if (normalization.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    normalization.errorCode(), normalization.errorMessage()));
        }
        ProjectActionValidationResult normalizedCommandResult =
                validator.validateCommand(normalization.normalizedCommand());
        if (normalizedCommandResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    normalizedCommandResult.getCode(), normalizedCommandResult.getMessage()));
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", normalization.commandForEvent());
        payload.put("requiresApproval", true);
        payload.put("originalCommand", normalization.originalCommand());
        payload.put("normalizedCommand", normalization.normalizedCommand());
        payload.put("commandForEvent", normalization.commandForEvent());
        payload.put("effectiveCwd", normalization.effectiveCwd());
        return Collections.singletonList(eventMapper.event(
                traceId, runId, artifactId, actionId, sequenceStart, "shell.action", payload));
    }

    private Map<String, Object> normalizedFilePayload(String normalizedFilePath) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("normalizedFilePath", normalizedFilePath);
        payload.put("filePath", normalizedFilePath);
        payload.put("path", normalizedFilePath);
        return payload;
    }

    private void logNormalizedPathIfNeeded(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            String originalFilePath,
            String normalizedFilePath) {
        if (originalFilePath == null || normalizedFilePath == null) {
            return;
        }
        String normalizedInput = originalFilePath.replace('\\', '/');
        if (normalizedInput.equals(normalizedFilePath)) {
            return;
        }
        log.info(
                "normalized native write file path: originalFilePath={}, normalizedFilePath={}, traceId={}, runId={}, artifactId={}, actionId={}",
                originalFilePath,
                normalizedFilePath,
                traceId,
                runId,
                artifactId,
                actionId);
    }

    /**
     * 将 LLM 提供的 raw arguments 解为 JsonNode；null / 空串视为空参数以便后续“缺字段”拒绝。
     * 任何 jackson 异常被转为 IllegalArgumentException，调用方转为 action.error；message 不附带原文。
     */
    private JsonNode parseArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return objectMapper.createObjectNode();
        }
        try {
            JsonNode node = objectMapper.readTree(argumentsJson);
            if (node == null || node.isNull()) {
                return objectMapper.createObjectNode();
            }
            if (!node.isObject()) {
                throw new IllegalArgumentException("tool arguments must be a JSON object");
            }
            return node;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException("tool arguments are not valid JSON");
        }
    }

    /**
     * 安全读字段为文本；不存在或非文本返回 null，令 validator 判定为缺必填。
     */
    private String textOrNull(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isTextual()) {
            return null;
        }
        return value.asText();
    }

}
