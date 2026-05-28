package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 追踪 build/native 运行中的 manifest 工具调用，确保 required files 来源于显式结构化声明。
 */
@Component
@RequiredArgsConstructor
public class NativeBuildManifestTracker {

    private final ProjectActionValidator validator;
    private final ProjectActionIncrementalJsonParser parser;

    /**
     * 为单次 v2 stream 打开隔离 session，避免多个 run 之间复用 arguments 聚合状态。
     */
    public Session openSession() {
        return new Session();
    }

    public class Session {
        private final ToolCallArgumentAccumulator accumulator = new ToolCallArgumentAccumulator();

        /**
         * 仅聚合 manifest tool 的增量参数，其他工具留给 ProjectAction 发射器处理。
         */
        public void onArgumentsDelta(LlmStreamEvent event) {
            if (!isManifestTool(event)) {
                return;
            }
            accumulator.append(event);
        }

        /**
         * tool call 完成后解析完整 manifest，并返回 required files 供完成门禁记录。
         */
        public ManifestDeclaration onToolCallCompleted(LlmStreamEvent event) {
            if (!isManifestTool(event)) {
                return null;
            }
            ToolCallArgumentAccumulator.State state = accumulator.complete(event);
            JsonNode fullArguments = parser.tryParseObject(state.getArgumentsJson());
            if (fullArguments == null) {
                throw invalidManifest("project_declare_manifest arguments must be a complete JSON object");
            }
            String schemaVersion = textOrNull(fullArguments, "schemaVersion");
            if (!ProjectActionToolDescriptors.SCHEMA_VERSION.equals(schemaVersion)) {
                throw invalidManifest("schemaVersion must be " + ProjectActionToolDescriptors.SCHEMA_VERSION);
            }
            JsonNode requiredFilesNode = fullArguments.get("requiredFiles");
            if (requiredFilesNode == null || !requiredFilesNode.isArray() || requiredFilesNode.isEmpty()) {
                throw invalidManifest("project_declare_manifest requiredFiles must be a non-empty string array");
            }
            List<String> requiredFiles = new ArrayList<>();
            for (JsonNode node : requiredFilesNode) {
                if (node == null || !node.isTextual() || node.asText().isBlank()) {
                    throw invalidManifest("project_declare_manifest requiredFiles must contain non-blank strings");
                }
                String path = node.asText().trim();
                ProjectActionValidationResult pathResult = validator.validateFilePath(path);
                if (pathResult.isRejected()) {
                    throw invalidManifest(pathResult.getMessage());
                }
                requiredFiles.add(path);
            }
            return new ManifestDeclaration(List.copyOf(requiredFiles));
        }

        /**
         * 仅当 toolName 命中 manifest 工具名时才由本 tracker 消费。
         */
        private boolean isManifestTool(LlmStreamEvent event) {
            return event != null && ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST.equals(event.getToolName());
        }
    }

    /**
     * 向主链路暴露最小 manifest 结果，只包含 required file path 列表。
     */
    public record ManifestDeclaration(List<String> requiredFiles) {
    }

    /**
     * manifest 参数错误属于可预期输入错误，统一收敛为 INVALID_REQUEST。
     */
    private BizException invalidManifest(String message) {
        return new BizException(ErrorCodes.INVALID_REQUEST, message);
    }

    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
    }
}
