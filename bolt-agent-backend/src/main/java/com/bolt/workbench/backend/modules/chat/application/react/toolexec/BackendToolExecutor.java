package com.bolt.workbench.backend.modules.chat.application.react.toolexec;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionPathNormalizationResult;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.react.loop.ReActExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolCallSnapshot;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.tool.ProjectRunCommandNormalizer;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandExecutor;
import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandRequest;
import com.bolt.workbench.backend.modules.workspace.application.runtime.WorkspaceCommandResult;
import com.bolt.workbench.backend.modules.workspace.domain.Workspace;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRepository;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevision;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevisionRepository;
import com.bolt.workbench.backend.modules.workspace.infrastructure.storage.FilesystemWorkspaceStorage;
import com.bolt.workbench.backend.modules.workspace.infrastructure.storage.WorkspaceSnapshotResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

@Component
public class BackendToolExecutor {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final Duration DEFAULT_COMMAND_TIMEOUT = Duration.ofMinutes(2);

    private final ObjectMapper objectMapper;
    private final ProjectActionValidator projectActionValidator;
    private final FilesystemWorkspaceStorage workspaceStorage;
    private final WorkspaceCommandExecutor workspaceCommandExecutor;
    private final WorkspaceRepository workspaceRepository;
    private final WorkspaceRevisionRepository workspaceRevisionRepository;
    private final ChatStreamV2Mapper chatStreamV2Mapper;
    private final Map<String, List<String>> activeCommandIdsByStep = new ConcurrentHashMap<>();

    public BackendToolExecutor(
            ObjectMapper objectMapper,
            ProjectActionValidator projectActionValidator,
            FilesystemWorkspaceStorage workspaceStorage,
            WorkspaceCommandExecutor workspaceCommandExecutor,
            WorkspaceRepository workspaceRepository,
            WorkspaceRevisionRepository workspaceRevisionRepository,
            ChatStreamV2Mapper chatStreamV2Mapper) {
        this.objectMapper = objectMapper;
        this.projectActionValidator = projectActionValidator;
        this.workspaceStorage = workspaceStorage;
        this.workspaceCommandExecutor = workspaceCommandExecutor;
        this.workspaceRepository = workspaceRepository;
        this.workspaceRevisionRepository = workspaceRevisionRepository;
        this.chatStreamV2Mapper = chatStreamV2Mapper;
    }

    public BackendToolExecutionResult execute(
            ReActExecutionContext context,
            int stepIndex,
            List<LlmToolCall> toolCalls) {
        Long workspaceId = context.getWorkspaceId();
        if (workspaceId == null) {
            throw new InvalidRequestException("workspaceId is required for backend tool execution");
        }
        String runId = context.getRunSession().getRunState().getRunId();
        List<LlmToolCall> safeToolCalls = toolCalls == null ? List.of() : toolCalls;
        List<AgentToolCallSnapshot> toolSnapshots = new ArrayList<>(safeToolCalls.size());
        List<AgentToolResultItem> toolResults = new ArrayList<>(safeToolCalls.size());
        List<ChatStreamEvent> streamEvents = new ArrayList<>(safeToolCalls.size() * 3);
        List<String> commandIds = java.util.Collections.synchronizedList(new ArrayList<>(safeToolCalls.size()));
        Set<String> expectedToolCallIds = new LinkedHashSet<>();
        String activeKey = activeKey(runId, stepIndex);

        try {
            activeCommandIdsByStep.put(activeKey, commandIds);
            for (LlmToolCall toolCall : safeToolCalls) {
                String toolCallId = resolveToolCallId(toolCall, commandIds.size());
                String toolName = toolCall == null ? null : toolCall.getToolName();
                String commandId = buildCommandId(runId, stepIndex, toolCallId);
                expectedToolCallIds.add(toolCallId);
                commandIds.add(commandId);
                toolSnapshots.add(AgentToolCallSnapshot.builder()
                        .toolCallId(toolCallId)
                        .toolName(toolName)
                        .commandId(commandId)
                        .build());
                streamEvents.add(chatStreamV2Mapper.toolCallStarted(runId, stepIndex, toolCallId, toolName));
                streamEvents.add(chatStreamV2Mapper.toolCallDelta(runId, stepIndex, toolCallId, toolName, "running"));
                toolResults.add(executeSingleTool(context, stepIndex, workspaceId, commandId, toolCallId, toolCall));
                streamEvents.add(chatStreamV2Mapper.toolCallCompleted(runId, stepIndex, toolCallId, toolName));
            }
            return BackendToolExecutionResult.builder()
                    .toolSnapshots(List.copyOf(toolSnapshots))
                    .streamEvents(List.copyOf(streamEvents))
                    .toolResultBatch(AgentToolResultBatch.builder()
                            .stepIndex(stepIndex)
                            .expectedToolCallIds(List.copyOf(expectedToolCallIds))
                            .finalCommandIds(List.copyOf(commandIds))
                            .toolResults(List.copyOf(toolResults))
                            .build())
                    .build();
        } finally {
            activeCommandIdsByStep.remove(activeKey);
        }
    }

    public void cancelActiveCommands(String runId, int stepIndex) {
        List<String> activeCommandIds = activeCommandIdsByStep.remove(activeKey(runId, stepIndex));
        if (activeCommandIds == null || activeCommandIds.isEmpty()) {
            return;
        }
        for (String commandId : activeCommandIds) {
            workspaceCommandExecutor.cancel(commandId);
        }
    }

    private AgentToolResultItem executeSingleTool(
            ReActExecutionContext context,
            int stepIndex,
            Long workspaceId,
            String commandId,
            String toolCallId,
            LlmToolCall toolCall) {
        String toolName = toolCall == null ? null : toolCall.getToolName();
        try {
            Map<String, Object> arguments = readArguments(toolCall == null ? null : toolCall.getArgumentsJson());
            return switch (toolName) {
                case ProjectActionToolDescriptors.READ_FILE -> executeReadFile(
                        commandId, context.getRunSession().getRunState().getRunId(), stepIndex, toolCallId, workspaceId, arguments);
                case ProjectActionToolDescriptors.WRITE_FILE -> executeWriteFile(
                        context, commandId, context.getRunSession().getRunState().getRunId(), stepIndex, toolCallId, workspaceId, arguments);
                case ProjectActionToolDescriptors.RUN_COMMAND -> executeRunCommand(
                        context, commandId, context.getRunSession().getRunState().getRunId(), stepIndex, toolCallId, workspaceId, arguments);
                default -> errorResult(
                        commandId,
                        context.getRunSession().getRunState().getRunId(),
                        stepIndex,
                        toolCallId,
                        toolName,
                        ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                        "Unsupported toolName: " + toolName);
            };
        } catch (InvalidRequestException exception) {
            return errorResult(
                    commandId,
                    context.getRunSession().getRunState().getRunId(),
                    stepIndex,
                    toolCallId,
                    toolName,
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    exception.getMessage());
        } catch (BizException exception) {
            return errorResult(
                    commandId,
                    context.getRunSession().getRunState().getRunId(),
                    stepIndex,
                    toolCallId,
                    toolName,
                    exception.getCode(),
                    exception.getMessage());
        } catch (Exception exception) {
            return errorResult(
                    commandId,
                    context.getRunSession().getRunState().getRunId(),
                    stepIndex,
                    toolCallId,
                    toolName,
                    "BACKEND_TOOL_EXECUTION_FAILED",
                    exception.getMessage() == null ? "Backend tool execution failed" : exception.getMessage());
        }
    }

    private AgentToolResultItem executeReadFile(
            String commandId,
            String runId,
            int stepIndex,
            String toolCallId,
            Long workspaceId,
            Map<String, Object> arguments) {
        String filePath = requireNormalizedFilePath(arguments, ProjectActionToolDescriptors.READ_FILE);
        String content = workspaceStorage.readText(workspaceId, filePath);
        return AgentToolResultItem.builder()
                .commandId(commandId)
                .runId(runId)
                .stepIndex(stepIndex)
                .toolCallId(toolCallId)
                .toolName(ProjectActionToolDescriptors.READ_FILE)
                .status("success")
                .summary("Read " + filePath)
                .filePath(filePath)
                .content(content)
                .bytes(utf8Bytes(content))
                .lines(countLines(content))
                .sha256(sha256(content))
                .build();
    }

    private AgentToolResultItem executeWriteFile(
            ReActExecutionContext context,
            String commandId,
            String runId,
            int stepIndex,
            String toolCallId,
            Long workspaceId,
            Map<String, Object> arguments) {
        String filePath = requireNormalizedFilePath(arguments, ProjectActionToolDescriptors.WRITE_FILE);
        Object contentValue = arguments.get("content");
        if (!(contentValue instanceof String content)) {
            throw new InvalidRequestException("write_file requires string content");
        }
        ProjectActionValidationResult contentValidation = projectActionValidator.validateFileContent(content);
        if (contentValidation.isRejected()) {
            throw new InvalidRequestException(contentValidation.getMessage());
        }
        workspaceStorage.writeText(workspaceId, filePath, content);
        persistWriteRevision(workspaceId, commandId, filePath, content);
        if (context.getExecutionState() != null) {
            context.getExecutionState().recordNativeWrittenFile(filePath);
        }
        return AgentToolResultItem.builder()
                .commandId(commandId)
                .runId(runId)
                .stepIndex(stepIndex)
                .toolCallId(toolCallId)
                .toolName(ProjectActionToolDescriptors.WRITE_FILE)
                .status("success")
                .summary("Wrote " + filePath)
                .filePath(filePath)
                .bytes(utf8Bytes(content))
                .lines(countLines(content))
                .sha256(sha256(content))
                .writtenFiles(List.of(filePath))
                .build();
    }

    private AgentToolResultItem executeRunCommand(
            ReActExecutionContext context,
            String commandId,
            String runId,
            int stepIndex,
            String toolCallId,
            Long workspaceId,
            Map<String, Object> arguments) {
        Object commandValue = arguments.get("command");
        if (!(commandValue instanceof String commandText)) {
            throw new InvalidRequestException("run_command requires string command");
        }
        ProjectRunCommandNormalizer.RunCommandNormalization normalization = ProjectRunCommandNormalizer.normalize(commandText);
        if (normalization.isRejected()) {
            throw new InvalidRequestException(normalization.errorMessage());
        }
        ProjectActionValidationResult commandValidation = projectActionValidator.validateCommand(normalization.normalizedCommand());
        if (commandValidation.isRejected()) {
            throw new InvalidRequestException(commandValidation.getMessage());
        }
        WorkspaceCommandResult commandResult = workspaceCommandExecutor.execute(WorkspaceCommandRequest.builder()
                .workspaceId(workspaceId)
                .commandId(commandId)
                .command(normalization.commandForEvent())
                .timeout(DEFAULT_COMMAND_TIMEOUT)
                .networkPolicy(resolveNetworkPolicy(normalization.normalizedCommand()))
                .build());
        if (context.getExecutionState() != null) {
            context.getExecutionState().recordNativeCommandAction(commandResult.getCommand());
        }
        String status = resolveCommandStatus(commandResult);
        return AgentToolResultItem.builder()
                .commandId(commandId)
                .runId(runId)
                .stepIndex(stepIndex)
                .toolCallId(toolCallId)
                .toolName(ProjectActionToolDescriptors.RUN_COMMAND)
                .status(status)
                .summary(buildRunCommandSummary(commandResult))
                .command(commandResult.getCommand())
                .exitCode(commandResult.getExitCode())
                .durationMs(commandResult.getDurationMs())
                .stdoutTail(commandResult.getStdoutTail())
                .stderrTail(commandResult.getStderrTail())
                .effectiveCwd(normalization.effectiveCwd())
                .errorCode(resolveCommandErrorCode(status, commandResult))
                .errorMessage(resolveCommandErrorMessage(status, commandResult))
                .build();
    }

    private String requireNormalizedFilePath(Map<String, Object> arguments, String toolName) {
        Object filePathValue = arguments.get("filePath");
        if (!(filePathValue instanceof String filePath)) {
            throw new InvalidRequestException(toolName + " requires string filePath");
        }
        ProjectActionPathNormalizationResult pathResult = projectActionValidator.normalizeFilePath(filePath);
        if (pathResult.isRejected()) {
            throw new InvalidRequestException(pathResult.getErrorMessage());
        }
        return pathResult.getNormalizedFilePath();
    }

    private Map<String, Object> readArguments(String argumentsJson) {
        if (argumentsJson == null || argumentsJson.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(argumentsJson, MAP_TYPE);
        } catch (JsonProcessingException exception) {
            throw new InvalidRequestException("tool arguments must be valid JSON object");
        }
    }

    private AgentToolResultItem errorResult(
            String commandId,
            String runId,
            int stepIndex,
            String toolCallId,
            String toolName,
            String errorCode,
            String errorMessage) {
        return AgentToolResultItem.builder()
                .commandId(commandId)
                .runId(runId)
                .stepIndex(stepIndex)
                .toolCallId(toolCallId)
                .toolName(toolName)
                .status("error")
                .summary(errorMessage)
                .errorCode(errorCode)
                .errorMessage(errorMessage)
                .build();
    }

    private void persistWriteRevision(Long workspaceId, String commandId, String filePath, String content) {
        Workspace workspace = workspaceRepository.findById(workspaceId).orElse(null);
        if (workspace == null) {
            return;
        }
        long nextRevisionNo = (workspace.getCurrentRevisionNo() == null ? 0L : workspace.getCurrentRevisionNo()) + 1L;
        WorkspaceSnapshotResult snapshotResult = workspaceStorage.snapshotRevision(workspaceId, nextRevisionNo);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("commandId", commandId);
        summary.put("toolName", ProjectActionToolDescriptors.WRITE_FILE);
        summary.put("filePath", filePath);
        summary.put("bytes", utf8Bytes(content));
        summary.put("lines", countLines(content));
        summary.put("sha256", sha256(content));
        appendSnapshotSummary(summary, snapshotResult);
        workspaceRevisionRepository.create(WorkspaceRevision.builder()
                .workspaceId(workspaceId)
                .revisionNo(nextRevisionNo)
                .summary(summary)
                .createdAt(OffsetDateTime.now())
                .build());
        workspaceRepository.updateCurrentRevision(workspaceId, nextRevisionNo, OffsetDateTime.now());
    }

    private String resolveToolCallId(LlmToolCall toolCall, int index) {
        if (toolCall != null && toolCall.getToolCallId() != null && !toolCall.getToolCallId().isBlank()) {
            return toolCall.getToolCallId();
        }
        return "tool-call-" + index;
    }

    private String buildCommandId(String runId, int stepIndex, String toolCallId) {
        return runId + ":step_" + stepIndex + ":" + toolCallId;
    }

    private String activeKey(String runId, int stepIndex) {
        return runId + ":" + stepIndex;
    }

    private String resolveNetworkPolicy(String normalizedCommand) {
        if (normalizedCommand == null) {
            return null;
        }
        String lower = normalizedCommand.toLowerCase(Locale.ROOT);
        if (lower.matches(".*\\b(npm|pnpm|yarn|bun)\\s+(install|add|create)\\b.*")) {
            return "allow";
        }
        return null;
    }

    private String resolveCommandStatus(WorkspaceCommandResult result) {
        int exitCode = safeExitCode(result);
        if (exitCode == 0) {
            return "success";
        }
        if (exitCode == 124) {
            return "timeout";
        }
        if (exitCode == 130) {
            return "cancelled";
        }
        return "error";
    }

    private String resolveCommandErrorCode(String status, WorkspaceCommandResult result) {
        return switch (status) {
            case "timeout" -> "COMMAND_TIMEOUT";
            case "cancelled" -> "COMMAND_CANCELLED";
            case "error" -> "COMMAND_EXIT_NONZERO";
            default -> null;
        };
    }

    private String resolveCommandErrorMessage(String status, WorkspaceCommandResult result) {
        if ("success".equals(status)) {
            return null;
        }
        String stderrTail = result == null ? null : result.getStderrTail();
        if (stderrTail != null && !stderrTail.isBlank()) {
            return stderrTail;
        }
        return "Command exited with code " + safeExitCode(result);
    }

    private String buildRunCommandSummary(WorkspaceCommandResult result) {
        String summary = "Command exited with code " + safeExitCode(result);
        if (result != null && result.getRevisionWarning() != null && !result.getRevisionWarning().isBlank()) {
            return summary + " (workspace revision not saved)";
        }
        return summary;
    }

    private int safeExitCode(WorkspaceCommandResult result) {
        return result == null || result.getExitCode() == null ? 127 : result.getExitCode();
    }

    private int utf8Bytes(String value) {
        return value == null ? 0 : value.getBytes(StandardCharsets.UTF_8).length;
    }

    private int countLines(String value) {
        if (value == null || value.isEmpty()) {
            return 0;
        }
        return value.split("\\R", -1).length;
    }

    private String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte next : bytes) {
                builder.append(String.format("%02x", next));
            }
            return builder.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to hash tool payload", exception);
        }
    }

    private void appendSnapshotSummary(Map<String, Object> summary, WorkspaceSnapshotResult snapshotResult) {
        if (summary == null || snapshotResult == null) {
            return;
        }
        summary.put("snapshotScope", snapshotResult.getSnapshotScope());
        summary.put("copiedFileCount", snapshotResult.getCopiedFileCount());
        summary.put("skippedDirectoryCount", snapshotResult.getSkippedDirectoryCount());
        summary.put("skippedSpecialNodeCount", snapshotResult.getSkippedSpecialNodeCount());
        summary.put("skippedTopLevelPaths", snapshotResult.getSkippedTopLevelPaths());
    }
}
