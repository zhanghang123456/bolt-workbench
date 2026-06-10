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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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

    public static final String DEFAULT_PROJECT_ROOT = "/home/project";
    public static final String CODE_COMMAND_EMPTY_AFTER_NORMALIZATION = "COMMAND_EMPTY_AFTER_NORMALIZATION";
    public static final String CODE_COMMAND_CWD_TRAVERSAL = "COMMAND_CWD_TRAVERSAL";
    public static final String CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN = "COMMAND_CWD_ABSOLUTE_FORBIDDEN";
    public static final String CODE_COMMAND_CWD_INVALID = "COMMAND_CWD_INVALID";

    private static final String LEGACY_PROJECT_ROOT = "/project";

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
        events.add(eventMapper.fileOpen(traceId, runId, artifactId, actionId, seq++, filePath));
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
        String command = textOrNull(arguments, "command");
        ProjectActionValidationResult commandResult = validator.validateCommand(command);
        if (commandResult.isRejected()) {
            return Collections.singletonList(eventMapper.actionError(
                    traceId, runId, artifactId, actionId, sequenceStart,
                    commandResult.getCode(), commandResult.getMessage()));
        }
        RunCommandNormalization normalization = normalizeRunCommand(command);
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

    /**
     * project_run_command 专用归一化：只处理命令起始处的一段简单 inline cd。
     */
    private RunCommandNormalization normalizeRunCommand(String command) {
        String originalCommand = command;
        String trimmedCommand = command == null ? "" : command.trim();
        if (trimmedCommand.isEmpty()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    ProjectActionValidator.CODE_COMMAND_EMPTY,
                    "command must not be blank");
        }
        StartingCd startingCd = parseStartingCd(trimmedCommand);
        if (startingCd == null) {
            return RunCommandNormalization.accepted(
                    originalCommand, trimmedCommand, trimmedCommand, DEFAULT_PROJECT_ROOT);
        }
        if (!startingCd.validSeparator()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd must be followed by '&&' or ';'");
        }
        DirectoryNormalization directory = normalizeCdTarget(startingCd.target());
        if (directory.isRejected()) {
            return RunCommandNormalization.rejected(
                    originalCommand, directory.errorCode(), directory.errorMessage());
        }
        String normalizedCommand = startingCd.rest().trim();
        if (normalizedCommand.isEmpty()) {
            return RunCommandNormalization.rejected(
                    originalCommand,
                    CODE_COMMAND_EMPTY_AFTER_NORMALIZATION,
                    "command is empty after inline cd normalization");
        }
        String commandForEvent = directory.relativeCwd().isEmpty()
                ? normalizedCommand
                : "cd " + shellPath(directory.relativeCwd()) + " && " + normalizedCommand;
        return RunCommandNormalization.accepted(
                originalCommand,
                normalizedCommand,
                commandForEvent,
                directory.effectiveCwd());
    }

    private StartingCd parseStartingCd(String command) {
        if (!command.startsWith("cd")) {
            return null;
        }
        if (command.length() > 2 && !Character.isWhitespace(command.charAt(2))) {
            return null;
        }
        int index = 2;
        while (index < command.length() && Character.isWhitespace(command.charAt(index))) {
            index++;
        }
        if (index >= command.length()) {
            return new StartingCd("", "", true);
        }
        String target;
        char first = command.charAt(index);
        if (first == '\'' || first == '"') {
            int close = closingQuote(command, index, first);
            if (close < 0) {
                return new StartingCd("", "", false);
            }
            target = command.substring(index + 1, close);
            index = close + 1;
        } else {
            int targetStart = index;
            while (index < command.length()) {
                char current = command.charAt(index);
                if (Character.isWhitespace(current) || current == ';' || current == '&') {
                    break;
                }
                index++;
            }
            target = command.substring(targetStart, index);
        }
        while (index < command.length() && Character.isWhitespace(command.charAt(index))) {
            index++;
        }
        if (index >= command.length()) {
            return new StartingCd(target, "", true);
        }
        if (command.startsWith("&&", index)) {
            return new StartingCd(target, command.substring(index + 2), true);
        }
        if (command.charAt(index) == ';') {
            return new StartingCd(target, command.substring(index + 1), true);
        }
        return new StartingCd(target, "", false);
    }

    private int closingQuote(String command, int openIndex, char quote) {
        for (int index = openIndex + 1; index < command.length(); index++) {
            char current = command.charAt(index);
            if (current == '\\' && quote == '"' && index + 1 < command.length()) {
                index++;
                continue;
            }
            if (current == quote) {
                return index;
            }
        }
        return -1;
    }

    private DirectoryNormalization normalizeCdTarget(String target) {
        if (target == null || target.isBlank()) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd target must not be blank");
        }
        if (containsControlCharacter(target)) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd target contains a control character");
        }
        if (target.startsWith("~") || hasWindowsDrivePrefix(target)) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_INVALID,
                    "inline cd target is outside the project root");
        }
        String normalizedTarget = target.replace('\\', '/');
        String relativeCwd;
        if (normalizedTarget.equals(LEGACY_PROJECT_ROOT) || normalizedTarget.equals(DEFAULT_PROJECT_ROOT)) {
            relativeCwd = "";
        } else if (normalizedTarget.startsWith(LEGACY_PROJECT_ROOT + "/")) {
            relativeCwd = normalizedTarget.substring((LEGACY_PROJECT_ROOT + "/").length());
        } else if (normalizedTarget.startsWith(DEFAULT_PROJECT_ROOT + "/")) {
            relativeCwd = normalizedTarget.substring((DEFAULT_PROJECT_ROOT + "/").length());
        } else if (normalizedTarget.startsWith("/")) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN,
                    "inline cd absolute target is outside the project root");
        } else {
            relativeCwd = normalizedTarget;
        }
        DirectoryNormalization directory = normalizeRelativeCwd(relativeCwd);
        if (directory.isRejected()) {
            return directory;
        }
        String effectiveCwd = directory.effectiveCwd();
        if (!DEFAULT_PROJECT_ROOT.equals(effectiveCwd) && !effectiveCwd.startsWith(DEFAULT_PROJECT_ROOT + "/")) {
            return DirectoryNormalization.rejected(
                    CODE_COMMAND_CWD_ABSOLUTE_FORBIDDEN,
                    "inline cd target is outside the project root");
        }
        return directory;
    }

    private DirectoryNormalization normalizeRelativeCwd(String relativeCwd) {
        List<String> segments = new ArrayList<>();
        String normalized = relativeCwd == null ? "" : relativeCwd.replace('\\', '/');
        for (String segment : normalized.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                return DirectoryNormalization.rejected(
                        CODE_COMMAND_CWD_TRAVERSAL,
                        "inline cd target contains '..' traversal segment");
            }
            segments.add(segment);
        }
        String projectRelative = String.join("/", segments);
        String effectiveCwd = projectRelative.isEmpty()
                ? DEFAULT_PROJECT_ROOT
                : DEFAULT_PROJECT_ROOT + "/" + projectRelative;
        return DirectoryNormalization.accepted(projectRelative, effectiveCwd);
    }

    private boolean containsControlCharacter(String value) {
        for (int index = 0; index < value.length(); index++) {
            char current = value.charAt(index);
            if (current < 0x20 || current == 0x7F) {
                return true;
            }
        }
        return false;
    }

    private boolean hasWindowsDrivePrefix(String value) {
        return value.length() >= 2
                && Character.isLetter(value.charAt(0))
                && value.charAt(1) == ':';
    }

    private String shellPath(String path) {
        if (path.matches("[A-Za-z0-9_./+-]+")) {
            return path;
        }
        return "'" + path.replace("'", "'\"'\"'") + "'";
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

    private record StartingCd(String target, String rest, boolean validSeparator) {
    }

    private record DirectoryNormalization(
            boolean accepted,
            String relativeCwd,
            String effectiveCwd,
            String errorCode,
            String errorMessage) {

        static DirectoryNormalization accepted(String relativeCwd, String effectiveCwd) {
            return new DirectoryNormalization(true, relativeCwd, effectiveCwd, null, null);
        }

        static DirectoryNormalization rejected(String errorCode, String errorMessage) {
            return new DirectoryNormalization(false, null, null, errorCode, errorMessage);
        }

        boolean isRejected() {
            return !accepted;
        }
    }

    private record RunCommandNormalization(
            boolean accepted,
            String originalCommand,
            String normalizedCommand,
            String commandForEvent,
            String effectiveCwd,
            String errorCode,
            String errorMessage) {

        static RunCommandNormalization accepted(
                String originalCommand,
                String normalizedCommand,
                String commandForEvent,
                String effectiveCwd) {
            return new RunCommandNormalization(
                    true, originalCommand, normalizedCommand, commandForEvent, effectiveCwd, null, null);
        }

        static RunCommandNormalization rejected(String originalCommand, String errorCode, String errorMessage) {
            return new RunCommandNormalization(false, originalCommand, null, null, null, errorCode, errorMessage);
        }

        boolean isRejected() {
            return !accepted;
        }
    }

}
