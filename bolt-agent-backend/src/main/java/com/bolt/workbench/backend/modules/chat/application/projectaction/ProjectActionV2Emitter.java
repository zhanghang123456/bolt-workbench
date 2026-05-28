package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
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
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ProjectAction typed SSE v2 发射器：从内部 tool arguments delta 产出校验后的 project.action.* 事件。
 * 本类是后端安全边界，禁止把完整 arguments 或 raw argumentsDelta 写入事件 data。
 */
@Component
@RequiredArgsConstructor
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
        private int nextSequence = 1;
        private boolean artifactOpened;
        private String activeFileKey;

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
            if (ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST.equals(state.getToolName())) {
                state.markClosed();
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
            state.markFailed();
            throw invalidArguments("Unsupported native project action tool");
        }

        private void tryOpenFile(ToolCallArgumentAccumulator.State state, List<ChatStreamEvent> events) {
            if (state.isFileOpened()) {
                return;
            }
            String schemaVersion = parser.readStringField(state.getArgumentsJson(), "schemaVersion");
            String operation = parser.readStringField(state.getArgumentsJson(), "operation");
            String path = parser.readStringField(state.getArgumentsJson(), "filePath");
            if (schemaVersion == null || operation == null || path == null) {
                return;
            }
            validateWriteMetadata(schemaVersion, operation, path, state);
            ensureArtifactOpened(events);
            events.add(event(ChatStreamEventType.PROJECT_ACTION_FILE_OPENED, Map.of(
                    "path", path,
                    "operation", operation,
                    "actionId", state.getActionId())));
            state.markFileOpened();
            activeFileKey = state.getKey();
        }

        private List<ChatStreamEvent> completeWriteFile(ToolCallArgumentAccumulator.State state) {
            CompletedWriteFile writeFile = validateCompleteWriteFile(state);
            List<ChatStreamEvent> events = new ArrayList<>();
            tryOpenFile(state, events);
            emitContentDelta(state, writeFile.content(), events);
            events.add(event(ChatStreamEventType.PROJECT_ACTION_FILE_CLOSED, Map.of(
                    "actionId", state.getActionId(),
                    "path", writeFile.path(),
                    "operation", writeFile.operation(),
                    "byteLength", writeFile.content().getBytes(StandardCharsets.UTF_8).length,
                    "sha256", sha256(writeFile.content()))));
            state.markClosed();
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
            return parser.readStringField(state.getArgumentsJson(), "schemaVersion") != null
                    && parser.readStringField(state.getArgumentsJson(), "operation") != null
                    && parser.readStringField(state.getArgumentsJson(), "filePath") != null;
        }

        private boolean hasCompleteWriteFileJson(ToolCallArgumentAccumulator.State state) {
            JsonNode fullArguments = parser.tryParseObject(state == null ? null : state.getArgumentsJson());
            return textOrNull(fullArguments, "schemaVersion") != null
                    && textOrNull(fullArguments, "operation") != null
                    && textOrNull(fullArguments, "filePath") != null
                    && textOrNull(fullArguments, "content") != null;
        }

        /**
         * 元数据一旦完整出现就先校验，即使该文件仍在等待 active 文件关闭也不延迟安全拒绝。
         */
        private void validateWriteMetadataIfAvailable(ToolCallArgumentAccumulator.State state) {
            String schemaVersion = parser.readStringField(state.getArgumentsJson(), "schemaVersion");
            String operation = parser.readStringField(state.getArgumentsJson(), "operation");
            String path = parser.readStringField(state.getArgumentsJson(), "filePath");
            if (schemaVersion == null || operation == null || path == null) {
                return;
            }
            validateWriteMetadata(schemaVersion, operation, path, state);
        }

        private CompletedWriteFile validateCompleteWriteFile(ToolCallArgumentAccumulator.State state) {
            JsonNode fullArguments = parser.tryParseObject(state.getArgumentsJson());
            if (fullArguments == null) {
                state.markFailed();
                throw invalidArguments("project_write_file arguments must be a complete JSON object");
            }
            String schemaVersion = textOrNull(fullArguments, "schemaVersion");
            String operation = textOrNull(fullArguments, "operation");
            String path = textOrNull(fullArguments, "filePath");
            String content = textOrNull(fullArguments, "content");
            validateWriteMetadata(schemaVersion, operation, path, state);
            if (content == null) {
                state.markFailed();
                throw invalidArguments("project_write_file content is required");
            }
            ProjectActionValidationResult contentResult = validator.validateFileContent(content);
            if (contentResult.isRejected()) {
                state.markFailed();
                throw invalidArguments(contentResult.getMessage());
            }
            return new CompletedWriteFile(path, operation, content);
        }

        private List<ChatStreamEvent> completeRunCommand(ToolCallArgumentAccumulator.State state) {
            JsonNode fullArguments = parser.tryParseObject(state.getArgumentsJson());
            String schemaVersion = textOrNull(fullArguments, "schemaVersion");
            String command = textOrNull(fullArguments, "command");
            if (!ProjectActionToolDescriptors.SCHEMA_VERSION.equals(schemaVersion)) {
                state.markFailed();
                throw invalidArguments("schemaVersion must be " + ProjectActionToolDescriptors.SCHEMA_VERSION);
            }
            ProjectActionValidationResult commandResult = validator.validateCommand(command);
            if (commandResult.isRejected()) {
                state.markFailed();
                throw invalidArguments(commandResult.getMessage());
            }
            List<ChatStreamEvent> events = new ArrayList<>();
            ensureArtifactOpened(events);
            events.add(event(ChatStreamEventType.PROJECT_ACTION_COMMAND_REQUESTED, Map.of(
                    "actionId", state.getActionId(),
                    "command", command,
                    "requiresApproval", true,
                    "riskLevel", "medium")));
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
                state.markFailed();
                throw invalidArguments(contentResult.getMessage());
            }
            String delta = content.substring(state.getEmittedContentChars());
            events.add(event(ChatStreamEventType.PROJECT_ACTION_FILE_DELTA, Map.of(
                    "actionId", state.getActionId(),
                    "delta", delta)));
            state.setEmittedContentChars(content.length());
        }

        private void validateWriteMetadata(String schemaVersion, String operation, String path, ToolCallArgumentAccumulator.State state) {
            if (!ProjectActionToolDescriptors.SCHEMA_VERSION.equals(schemaVersion)) {
                state.markFailed();
                throw invalidArguments("schemaVersion must be " + ProjectActionToolDescriptors.SCHEMA_VERSION);
            }
            if (!"write".equals(operation)) {
                state.markFailed();
                throw invalidArguments("project_write_file operation must be write");
            }
            ProjectActionValidationResult pathResult = validator.validateFilePath(path);
            if (pathResult.isRejected()) {
                state.markFailed();
                throw invalidArguments(pathResult.getMessage());
            }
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
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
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

    private record CompletedWriteFile(String path, String operation, String content) {
    }
}
