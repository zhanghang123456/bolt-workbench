package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionPathNormalizationResult;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureCategory;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.tool.ProjectRunCommandNormalizer;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * ProjectAction typed SSE v2 发射器：从内部 tool arguments delta 产出校验后的 project.action.* 事件。
 * 本类是后端安全边界，禁止把完整 arguments 或 raw argumentsDelta 写入事件 data。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ProjectActionV2Emitter {

    private static final int PROTOCOL_VERSION = 2;
    private static final String DEFAULT_ARTIFACT_TITLE = "Native Project Actions";

    private final ProjectActionValidator validator;
    private final ProjectActionIncrementalJsonParser parser;

    /**
     * 为单次 chat stream 创建隔离 session，确保 sequence 与 accumulator 不跨 run 污染。
     */
    public Session openSession(String traceId, String runId) {
        return new Session(traceId, runId == null || runId.isBlank() ? traceId : runId);
    }

    public class Session {
        private final String traceId;
        private final String runId;
        private final String artifactId;
        private final ToolCallArgumentAccumulator accumulator = new ToolCallArgumentAccumulator();
        private final Map<String, String> normalizedFilePaths = new LinkedHashMap<>();
        private int nextSequence = 1;
        private boolean artifactOpened;
        private String activeFileKey;
        private ToolCallFailureResult lastFailure;

        private Session(String traceId, String runId) {
            this.traceId = traceId;
            this.runId = runId;
            this.artifactId = (runId == null || runId.isBlank()) ? "native-tools" : "native-tools-" + runId;
        }

        /**
         * 处理 provider arguments delta：元数据校验通过后立即 open，content 安全前缀可用后增量下发。
         */
        public List<ChatStreamEvent> onArgumentsDelta(LlmStreamEvent event) {
            ToolCallArgumentAccumulator.State state = accumulator.append(event);
            if (state.isFailed() || state.isClosed()) {
                return List.of();
            }
            if (!ProjectActionToolDescriptors.PROJECT_WRITE_FILE.equals(state.getToolName())) {
                return List.of();
            }
            List<ChatStreamEvent> events = new ArrayList<>();
            validateWriteMetadataIfAvailable(state);
            if (state.isFailed()) {
                return failureDisplayEvents(state);
            }
            if (canEmitFile(state)) {
                tryOpenFile(state, events);
                emitContentDeltaIfAvailable(state, events);
                if (hasCompleteWriteFileJson(state)) {
                    events.addAll(completeWriteFile(state));
                    flushDeferredFileEvents(events);
                }
            } else if (activeFileKey == null) {
                flushDeferredFileEvents(events);
            }
            return events;
        }

        /**
         * tool.call.completed 后校验完整 arguments，并输出 file.closed / command.requested。
         */
        public List<ChatStreamEvent> onToolCallCompleted(LlmStreamEvent event) {
            ToolCallArgumentAccumulator.State state = accumulator.complete(event);
            if (state.isFailed() || state.isClosed()) {
                return List.of();
            }
            if (ProjectActionToolDescriptors.PROJECT_WRITE_FILE.equals(state.getToolName())) {
                if (!canEmitFile(state)) {
                    validateCompleteWriteFile(state);
                    return List.of();
                }
                List<ChatStreamEvent> events = new ArrayList<>(completeWriteFile(state));
                flushDeferredFileEvents(events);
                return events;
            }
            if (ProjectActionToolDescriptors.PROJECT_RUN_COMMAND.equals(state.getToolName())) {
                return completeRunCommand(state);
            }
            return failState(
                    state,
                    ToolCallFailureCategory.INPUT_SCHEMA_ERROR,
                    ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                    "Unsupported native project action tool");
        }

        /**
         * 读取最近一次前置失败结果；消费后即清空，避免同一错误跨多个 tool call 泄漏。
         */
        public Optional<ToolCallFailureResult> takeLastFailure() {
            ToolCallFailureResult failure = lastFailure;
            lastFailure = null;
            return Optional.ofNullable(failure);
        }

        private void tryOpenFile(ToolCallArgumentAccumulator.State state, List<ChatStreamEvent> events) {
            if (state.isFileOpened()) {
                return;
            }
            String normalizedFilePath = normalizedFilePath(state);
            if (normalizedFilePath == null) {
                if (state.isFailed()) {
                    events.addAll(failureDisplayEvents(state));
                }
                return;
            }
            ensureArtifactOpened(events);
            events.add(event(ChatStreamEventType.PROJECT_ACTION_FILE_OPENED, normalizedWriteFilePayload(
                    state.getActionId(),
                    normalizedFilePath)));
            state.markFileOpened();
            activeFileKey = state.getKey();
        }

        private List<ChatStreamEvent> completeWriteFile(ToolCallArgumentAccumulator.State state) {
            if (state != null && state.isFailed()) {
                return List.of();
            }
            CompletedWriteFile writeFile = validateCompleteWriteFile(state);
            if (writeFile == null || state.isFailed()) {
                return failureDisplayEvents(state);
            }
            List<ChatStreamEvent> events = new ArrayList<>();
            tryOpenFile(state, events);
            if (state.isFailed()) {
                return events;
            }
            emitContentDelta(state, writeFile.content(), events);
            events.add(event(ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED, normalizedWriteFilePayload(
                    state.getActionId(),
                    writeFile.normalizedFilePath(),
                    writeFile.content().getBytes(StandardCharsets.UTF_8).length,
                    sha256(writeFile.content()))));
            state.markClosed();
            normalizedFilePaths.remove(state.getKey());
            if (state.getKey().equals(activeFileKey)) {
                activeFileKey = null;
            }
            return events;
        }

        /**
         * 将已累计的非 active 文件按首次出现顺序补发，保证 closed 后才 opened 下一个文件。
         */
        private void flushDeferredFileEvents(List<ChatStreamEvent> events) {
            boolean progressed;
            do {
                progressed = false;
                if (activeFileKey != null) {
                    return;
                }
                for (ToolCallArgumentAccumulator.State candidate : accumulator.statesInOrder()) {
                    if (!isPendingWriteFile(candidate) || !hasCompleteWriteMetadata(candidate)) {
                        continue;
                    }
                    tryOpenFile(candidate, events);
                    emitContentDeltaIfAvailable(candidate, events);
                    if (hasCompleteWriteFileJson(candidate)) {
                        events.addAll(completeWriteFile(candidate));
                        progressed = true;
                        break;
                    }
                    return;
                }
            } while (progressed);
        }

        private boolean canEmitFile(ToolCallArgumentAccumulator.State state) {
            return state != null && (activeFileKey == null || state.getKey().equals(activeFileKey));
        }

        private boolean isPendingWriteFile(ToolCallArgumentAccumulator.State state) {
            return state != null
                    && !state.isFailed()
                    && !state.isClosed()
                    && ProjectActionToolDescriptors.PROJECT_WRITE_FILE.equals(state.getToolName());
        }

        private boolean hasCompleteWriteMetadata(ToolCallArgumentAccumulator.State state) {
            return parser.readStringField(state.getArgumentsJson(), "filePath") != null;
        }

        private boolean hasCompleteWriteFileJson(ToolCallArgumentAccumulator.State state) {
            JsonNode fullArguments = parser.tryParseObject(state == null ? null : state.getArgumentsJson());
            return textOrNull(fullArguments, "filePath") != null
                    && textOrNull(fullArguments, "content") != null;
        }

        /**
         * 元数据一旦完整出现就先校验，即使该文件仍在等待 active 文件关闭也不延迟安全拒绝。
         */
        private void validateWriteMetadataIfAvailable(ToolCallArgumentAccumulator.State state) {
            String path = parser.readStringField(state.getArgumentsJson(), "filePath");
            if (path == null) {
                return;
            }
            normalizedFilePath(state);
        }

        private CompletedWriteFile validateCompleteWriteFile(ToolCallArgumentAccumulator.State state) {
            JsonNode fullArguments = parser.tryParseObject(state.getArgumentsJson());
            if (fullArguments == null) {
                failState(
                        state,
                        ToolCallFailureCategory.INPUT_SCHEMA_ERROR,
                        ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                        "project_write_file arguments must be a complete JSON object");
                return null;
            }
            String path = textOrNull(fullArguments, "filePath");
            String content = textOrNull(fullArguments, "content");
            if (path == null) {
                failState(
                        state,
                        ToolCallFailureCategory.INPUT_SCHEMA_ERROR,
                        ProjectActionValidator.CODE_MISSING_FILE_PATH,
                        "project_write_file filePath is required");
                return null;
            }
            String normalizedFilePath = normalizedFilePath(state);
            if (normalizedFilePath == null) {
                return null;
            }
            if (content == null) {
                failState(
                        state,
                        ToolCallFailureCategory.INPUT_SCHEMA_ERROR,
                        ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                        "project_write_file content is required");
                return null;
            }
            ProjectActionValidationResult contentResult = validator.validateFileContent(content);
            if (contentResult.isRejected()) {
                failValidation(state, contentResult);
                return null;
            }
            return new CompletedWriteFile(normalizedFilePath, content);
        }

        private List<ChatStreamEvent> completeRunCommand(ToolCallArgumentAccumulator.State state) {
            JsonNode fullArguments = parser.tryParseObject(state.getArgumentsJson());
            String command = textOrNull(fullArguments, "command");
            ProjectRunCommandNormalizer.RunCommandNormalization normalization =
                    ProjectRunCommandNormalizer.normalize(command);
            if (normalization.isRejected()) {
                return failState(
                        state,
                        semanticCategory(normalization.errorCode()),
                        normalization.errorCode(),
                        normalization.errorMessage());
            }
            ProjectActionValidationResult commandResult = validator.validateCommand(normalization.normalizedCommand());
            if (commandResult.isRejected()) {
                return failValidation(state, commandResult);
            }
            List<ChatStreamEvent> events = new ArrayList<>();
            ensureArtifactOpened(events);
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("actionId", state.getActionId());
            payload.put("command", normalization.commandForEvent());
            payload.put("commandForEvent", normalization.commandForEvent());
            payload.put("effectiveCwd", normalization.effectiveCwd());
            payload.put("normalizedCommand", normalization.normalizedCommand());
            payload.put("originalCommand", normalization.originalCommand());
            payload.put("requiresApproval", true);
            payload.put("riskLevel", "medium");
            events.add(event(ChatStreamEventType.PROJECT_ACTION_COMMAND_REQUESTED, payload));
            state.markClosed();
            return events;
        }

        private void emitContentDeltaIfAvailable(ToolCallArgumentAccumulator.State state, List<ChatStreamEvent> events) {
            if (!state.isFileOpened()) {
                return;
            }
            String contentPrefix = parser.readContentPrefix(state.getArgumentsJson());
            emitContentDelta(state, contentPrefix, events);
        }

        private void emitContentDelta(ToolCallArgumentAccumulator.State state, String content, List<ChatStreamEvent> events) {
            if (content == null || content.length() <= state.getEmittedContentChars()) {
                return;
            }
            ProjectActionValidationResult contentResult = validator.validateFileContent(content);
            if (contentResult.isRejected()) {
                events.addAll(failValidation(state, contentResult));
                return;
            }
            String delta = content.substring(state.getEmittedContentChars());
            String normalizedFilePath = normalizedFilePath(state);
            if (normalizedFilePath == null) {
                if (state.isFailed()) {
                    events.addAll(failureDisplayEvents(state));
                }
                return;
            }
            events.add(event(ChatStreamEventType.PROJECT_ACTION_FILE_DELTA, normalizedWriteFilePayload(
                    state.getActionId(),
                    normalizedFilePath,
                    delta)));
            state.setEmittedContentChars(content.length());
        }

        private String normalizedFilePath(ToolCallArgumentAccumulator.State state) {
            if (state == null || state.isFailed()) {
                return null;
            }
            String cached = normalizedFilePaths.get(state.getKey());
            if (cached != null) {
                return cached;
            }
            String path = parser.readStringField(state.getArgumentsJson(), "filePath");
            if (path == null) {
                return null;
            }
            ProjectActionPathNormalizationResult pathResult = validator.normalizeFilePath(path);
            if (pathResult.isRejected()) {
                failState(
                        state,
                        semanticCategory(pathResult.getErrorCode()),
                        pathResult.getErrorCode(),
                        pathResult.getErrorMessage());
                return null;
            }
            String normalizedFilePath = pathResult.getNormalizedFilePath();
            normalizedFilePaths.put(state.getKey(), normalizedFilePath);
            logNormalizedPathIfNeeded(path, normalizedFilePath);
            return normalizedFilePath;
        }

        /**
         * 将 validator rejection 同时映射为展示事件与自动 observation 候选结果。
         */
        private List<ChatStreamEvent> failValidation(
                ToolCallArgumentAccumulator.State state,
                ProjectActionValidationResult validationResult) {
            if (validationResult == null) {
                return failState(
                        state,
                        ToolCallFailureCategory.INPUT_SCHEMA_ERROR,
                        ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID,
                        "Invalid project action arguments");
            }
            return failState(
                    state,
                    semanticCategory(validationResult.getCode()),
                    validationResult.getCode(),
                    validationResult.getMessage());
        }

        /**
         * 统一记录最近一次失败，供 ReAct 层自动回灌 observation，同时保留 action.error 展示事件。
         */
        private List<ChatStreamEvent> failState(
                ToolCallArgumentAccumulator.State state,
                ToolCallFailureCategory category,
                String errorCode,
                String message) {
            if (state != null) {
                state.markFailed();
                normalizedFilePaths.remove(state.getKey());
                if (state.getKey().equals(activeFileKey)) {
                    activeFileKey = null;
                }
            }
            lastFailure = ToolCallFailureResult.builder()
                    .success(false)
                    .category(category)
                    .errorCode(errorCode)
                    .message(message == null ? "Invalid project action arguments" : message)
                    .retryable(true)
                    .toolName(state == null ? null : state.getToolName())
                    .toolCallId(state == null ? null : state.getToolCallId())
                    .actionId(state == null ? null : state.getActionId())
                    .safeArgumentsSummary(argumentsSummary(state))
                    .build();
            return failureDisplayEvents(state);
        }

        private List<ChatStreamEvent> failureDisplayEvents(ToolCallArgumentAccumulator.State state) {
            if (lastFailure == null) {
                return List.of();
            }
            Map<String, Object> data = new LinkedHashMap<>();
            putIfPresent(data, "actionId", state == null ? null : state.getActionId());
            putIfPresent(data, "code", lastFailure.getErrorCode());
            putIfPresent(data, "message", lastFailure.getMessage());
            return List.of(event(ChatStreamEventType.PROJECT_ACTION_ACTION_ERROR, data));
        }

        /**
         * 只保留稳定安全字段，避免把完整 arguments 原文写回 observation 或运行态。
         */
        private Map<String, Object> argumentsSummary(ToolCallArgumentAccumulator.State state) {
            Map<String, Object> summary = new LinkedHashMap<>();
            if (state == null) {
                return summary;
            }
            putIfPresent(summary, "toolCallId", state.getToolCallId());
            putIfPresent(summary, "actionId", state.getActionId());
            putIfPresent(summary, "toolName", state.getToolName());
            String filePath = parser.readStringField(state.getArgumentsJson(), "filePath");
            String command = parser.readStringField(state.getArgumentsJson(), "command");
            putIfPresent(summary, "filePath", filePath);
            putIfPresent(summary, "command", command);
            return summary;
        }

        /**
         * 缺字段/类型/JSON 结构归 schema；路径/大小/命令策略等 validator 拒绝归 semantic。
         */
        private ToolCallFailureCategory semanticCategory(String errorCode) {
            if (ProjectActionValidator.CODE_TOOL_ARGUMENTS_INVALID.equals(errorCode)) {
                return ToolCallFailureCategory.INPUT_SCHEMA_ERROR;
            }
            return ToolCallFailureCategory.INPUT_SEMANTIC_ERROR;
        }

        private void ensureArtifactOpened(List<ChatStreamEvent> events) {
            if (artifactOpened) {
                return;
            }
            events.add(event(ChatStreamEventType.PROJECT_ACTION_ARTIFACT_OPENED, Map.of(
                    "actionId", artifactId,
                    "title", DEFAULT_ARTIFACT_TITLE)));
            artifactOpened = true;
        }

        private ChatStreamEvent event(ChatStreamEventType type, Map<String, Object> specificData) {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("version", PROTOCOL_VERSION);
            data.put("runId", runId);
            data.put("artifactId", artifactId);
            data.put("sequence", nextSequence++);
            if (traceId != null) {
                data.put("traceId", traceId);
            }
            if (specificData != null) {
                data.putAll(specificData);
            }
            return ChatStreamEvent.of(type, data);
        }

        private Map<String, Object> normalizedWriteFilePayload(String actionId, String normalizedFilePath) {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("actionId", actionId);
            payload.put("normalizedFilePath", normalizedFilePath);
            return payload;
        }

        private Map<String, Object> normalizedWriteFilePayload(
                String actionId,
                String normalizedFilePath,
                String delta) {
            Map<String, Object> payload = normalizedWriteFilePayload(actionId, normalizedFilePath);
            payload.put("delta", delta);
            return payload;
        }

        private Map<String, Object> normalizedWriteFilePayload(
                String actionId,
                String normalizedFilePath,
                long byteLength,
                String sha256) {
            Map<String, Object> payload = normalizedWriteFilePayload(actionId, normalizedFilePath);
            payload.put("byteLength", Math.toIntExact(byteLength));
            payload.put("sha256", sha256);
            return payload;
        }

        private void logNormalizedPathIfNeeded(String originalFilePath, String normalizedFilePath) {
            if (originalFilePath == null || normalizedFilePath == null) {
                return;
            }
            String normalizedInput = originalFilePath.replace('\\', '/');
            boolean absoluteProjectPath =
                    normalizedInput.startsWith("/home/project") || normalizedInput.startsWith("/project");
            if (!absoluteProjectPath || normalizedInput.equals(normalizedFilePath)) {
                return;
            }
            log.info(
                    "normalized native write file path: originalFilePath={}, normalizedFilePath={}, traceId={}, runId={}, artifactId={}",
                    originalFilePath,
                    normalizedFilePath,
                    traceId,
                    runId,
                    artifactId);
        }
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
    }

    private void putIfPresent(Map<String, Object> data, String key, Object value) {
        if (value != null) {
            data.put(key, value);
        }
    }

    private BizException invalidArguments(String message) {
        return new BizException(ErrorCodes.INVALID_REQUEST, message == null ? "Invalid project action arguments" : message);
    }

    private String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to hash ProjectAction content", ex);
        }
    }

    private record CompletedWriteFile(String normalizedFilePath, String content) {
    }
}
