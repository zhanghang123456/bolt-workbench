package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * T07 第三阶段第一环：将 LLM 返回的单个 native tool-call 归一为 ProjectAction v1 事件序列。
 * 与旧文本协议解耦：native tool-call 同样走 ProjectActionValidator 和结构化事件 mapper。
 * 任何被拒绝的参数只能产出 action.error，不得下发文件写入或命令动作。
 */
@Component
@RequiredArgsConstructor
public class NativeToolCallAdapter {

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
        ProjectActionValidationResult schemaResult = validateSchemaVersion(arguments);
        if (schemaResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    schemaResult.getCode(), schemaResult.getMessage()));
        }
        String operation = textOrNull(arguments, "operation");
        if (!"write".equals(operation)) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "project_write_file operation must be write"));
        }
        String filePath = textOrNull(arguments, "filePath");
        ProjectActionValidationResult pathResult = validator.validateFilePath(filePath);
        if (pathResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    pathResult.getCode(), pathResult.getMessage()));
        }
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
        events.add(eventMapper.fileOpen(traceId, runId, artifactId, actionId, seq++, filePath, "write"));
        if (!content.isEmpty()) {
            events.add(eventMapper.fileDelta(traceId, runId, artifactId, actionId, seq++, content));
        }
        events.add(eventMapper.fileClose(traceId, runId, artifactId, actionId, seq, byteLength, null));
        return events;
    }

    /**
     * project_run_command 参数路径：命令需过 validator；通过后仅产出 shell.action（默认要人工确认）。
     * 这里尚未区分 shell vs start，答加由后续阶段拓展为独立的 native tool name 与策略。
     */
    private List<ProjectActionEventDto> convertRunCommand(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequenceStart,
            JsonNode arguments) {
        ProjectActionValidationResult schemaResult = validateSchemaVersion(arguments);
        if (schemaResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    schemaResult.getCode(), schemaResult.getMessage()));
        }
        String command = textOrNull(arguments, "command");
        ProjectActionValidationResult commandResult = validator.validateCommand(command);
        if (commandResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    commandResult.getCode(), commandResult.getMessage()));
        }
        return Collections.singletonList(eventMapper.shellAction(
                traceId, runId, artifactId, actionId, sequenceStart, command, true));
    }

    /**
     * native tool 参数必须携带冻结 schemaVersion；缺失或不匹配统一视为参数无效。
     */
    private ProjectActionValidationResult validateSchemaVersion(JsonNode arguments) {
        String schemaVersion = textOrNull(arguments, "schemaVersion");
        if (!ProjectActionToolDescriptors.SCHEMA_VERSION.equals(schemaVersion)) {
            return ProjectActionValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "schemaVersion must be " + ProjectActionToolDescriptors.SCHEMA_VERSION);
        }
        return ProjectActionValidationResult.accepted();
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
