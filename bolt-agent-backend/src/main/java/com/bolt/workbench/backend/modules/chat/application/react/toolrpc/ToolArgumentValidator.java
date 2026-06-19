package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionPathNormalizationResult;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.ProjectRunCommandNormalizer;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ToolArgumentValidator {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;
    private final ProjectActionValidator projectActionValidator;

    public ToolArgumentValidationResult validate(LlmToolCall toolCall) {
        if (toolCall == null || toolCall.getToolName() == null || toolCall.getToolName().isBlank()) {
            return ToolArgumentValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "toolName must not be blank");
        }
        Map<String, Object> arguments = readArguments(toolCall.getArgumentsJson());
        if (arguments.containsKey("__parseError")) {
            return ToolArgumentValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "tool arguments must be valid JSON object");
        }
        return switch (toolCall.getToolName()) {
            case ProjectActionToolDescriptors.PROJECT_WRITE_FILE -> validateWriteFile(arguments);
            case "project_read_file" -> validateReadFile(arguments);
            case ProjectActionToolDescriptors.PROJECT_RUN_COMMAND -> validateRunCommand(arguments);
            default -> ToolArgumentValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "Unsupported toolName: " + toolCall.getToolName());
        };
    }

    private ToolArgumentValidationResult validateWriteFile(Map<String, Object> arguments) {
        Object filePath = arguments.get("filePath");
        Object content = arguments.get("content");
        if (!(filePath instanceof String filePathText) || !(content instanceof String contentText)) {
            return ToolArgumentValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "project_write_file requires string filePath and content");
        }
        ProjectActionPathNormalizationResult pathResult = projectActionValidator.normalizeFilePath(filePathText);
        if (pathResult.isRejected()) {
            return ToolArgumentValidationResult.rejected(pathResult.getErrorCode(), pathResult.getErrorMessage());
        }
        ProjectActionValidationResult contentResult = projectActionValidator.validateFileContent(contentText);
        if (contentResult.isRejected()) {
            return ToolArgumentValidationResult.rejected(
                    contentResult.getCode(),
                    contentResult.getMessage());
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        normalized.put("filePath", pathResult.getNormalizedFilePath());
        normalized.put("content", contentText);
        return ToolArgumentValidationResult.accepted(normalized);
    }

    private ToolArgumentValidationResult validateReadFile(Map<String, Object> arguments) {
        Object filePath = arguments.get("filePath");
        if (!(filePath instanceof String filePathText)) {
            return ToolArgumentValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "project_read_file requires string filePath");
        }
        ProjectActionPathNormalizationResult pathResult = projectActionValidator.normalizeFilePath(filePathText);
        if (pathResult.isRejected()) {
            return ToolArgumentValidationResult.rejected(pathResult.getErrorCode(), pathResult.getErrorMessage());
        }
        return ToolArgumentValidationResult.accepted(Map.of("filePath", pathResult.getNormalizedFilePath()));
    }

    private ToolArgumentValidationResult validateRunCommand(Map<String, Object> arguments) {
        Object command = arguments.get("command");
        if (!(command instanceof String commandText)) {
            return ToolArgumentValidationResult.rejected(
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "project_run_command requires a string command");
        }
        ProjectRunCommandNormalizer.RunCommandNormalization normalization = ProjectRunCommandNormalizer.normalize(commandText);
        if (normalization.isRejected()) {
            return ToolArgumentValidationResult.rejected(
                    normalization.errorCode(),
                    normalization.errorMessage());
        }
        ProjectActionValidationResult validationResult = projectActionValidator.validateCommand(normalization.normalizedCommand());
        if (validationResult.isRejected()) {
            return ToolArgumentValidationResult.rejected(
                    validationResult.getCode(),
                    validationResult.getMessage());
        }
        return ToolArgumentValidationResult.accepted(Map.of("command", normalization.commandForEvent()));
    }

    private Map<String, Object> readArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(argumentsJson, MAP_TYPE);
        } catch (JsonProcessingException ex) {
            return Map.of("__parseError", argumentsJson);
        }
    }
}
