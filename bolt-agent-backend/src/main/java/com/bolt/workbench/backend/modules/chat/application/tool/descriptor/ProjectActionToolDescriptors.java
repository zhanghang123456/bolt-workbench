package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * ReAct backend tool calling 冻结的基础工具集合。
 * Schema 与契约索引保持一致，运行时仍必须经过 ProjectActionValidator。
 */
public final class ProjectActionToolDescriptors {

    /** 文件读取工具名。 */
    public static final String READ_FILE = "read_file";

    /** 文件写入工具名。 */
    public static final String WRITE_FILE = "write_file";

    /** 命令执行工具名。 */
    public static final String RUN_COMMAND = "run_command";

    /** 文件读取工具严格参数 schema：只允许 workspace 内相对路径。 */
    public static final String READ_FILE_SCHEMA_JSON =
            """
            {
              "type": "object",
              "description": "Read a UTF-8 text file from the backend workspace. filePath must be workspace-relative, for example src/App.tsx.",
              "additionalProperties": false,
              "properties": {
                "filePath": {
                  "type": "string",
                  "description": "Workspace-relative file path inside the backend workspace root."
                }
              },
              "required": ["filePath"]
            }
            """;

    /** 文件写入工具严格参数 schema：只允许写完整文件内容，不允许 append/patch。 */
    public static final String WRITE_FILE_SCHEMA_JSON =
            """
            {
              "type": "object",
              "description": "Create or replace a workspace file with complete UTF-8 text content. filePath must be workspace-relative, for example src/App.tsx.",
              "additionalProperties": false,
              "properties": {
                "filePath": {
                  "type": "string",
                  "description": "Workspace-relative file path inside the backend workspace root."
                },
                "content": {
                  "type": "string",
                  "description": "Complete text file content without markdown fences or explanations."
                }
              },
              "required": ["filePath", "content"]
            }
            """;

    /** 命令执行工具严格参数 schema：审批与网络策略由后端决定，不由模型参数决定。 */
    public static final String RUN_COMMAND_SCHEMA_JSON =
            """
            {
              "type": "object",
              "description": "Run a short-lived backend workspace command such as build, test, install, or validation.",
              "additionalProperties": false,
              "properties": {
                "command": {
                  "type": "string",
                  "description": "Workspace command to execute from the backend workspace root."
                }
              },
              "required": ["command"]
            }
            """;

    /** read_file 工具描述符实例，包含稳定 schema hash。 */
    public static final ProjectActionToolDescriptor READ = ProjectActionToolDescriptor.builder()
            .name(READ_FILE)
            .description("Read a UTF-8 text file from the backend workspace using a workspace-relative filePath.")
            .parameterSchemaJson(READ_FILE_SCHEMA_JSON)
            .schemaHash(schemaHash(READ_FILE_SCHEMA_JSON))
            .build();

    /** write_file 工具描述符实例，包含稳定 schema hash。 */
    public static final ProjectActionToolDescriptor WRITE = ProjectActionToolDescriptor.builder()
            .name(WRITE_FILE)
            .description("Create or replace a backend workspace file with complete UTF-8 text content.")
            .parameterSchemaJson(WRITE_FILE_SCHEMA_JSON)
            .schemaHash(schemaHash(WRITE_FILE_SCHEMA_JSON))
            .build();

    /** run_command 工具描述符实例，包含稳定 schema hash。 */
    public static final ProjectActionToolDescriptor RUN = ProjectActionToolDescriptor.builder()
            .name(RUN_COMMAND)
            .description("Run a short-lived backend workspace command such as build, test, install, or validation.")
            .parameterSchemaJson(RUN_COMMAND_SCHEMA_JSON)
            .schemaHash(schemaHash(RUN_COMMAND_SCHEMA_JSON))
            .build();

    /** 当前 ReAct 闭环主路径只保留真实执行工具。 */
    public static final List<ProjectActionToolDescriptor> ACTIVE_SET = List.of(READ, WRITE, RUN);

    /** 与 `ACTIVE_SET` 相同的最小工具集合别名。 */
    @Deprecated
    public static final List<ProjectActionToolDescriptor> MINIMAL_SET = ACTIVE_SET;

    private ProjectActionToolDescriptors() {
        // 工具常量类，禁止实例化。
    }

    /**
     * 生成字段顺序无关的 sha256，避免 JSON 格式化变化导致观测 hash 抖动。
     */
    public static String schemaHash(String schemaJson) {
        try {
            ObjectMapper mapper = new ObjectMapper();
            JsonNode canonical = canonicalize(mapper.readTree(schemaJson));
            String canonicalJson = mapper.writeValueAsString(canonical);
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(canonicalJson.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to hash ProjectAction tool schema", ex);
        }
    }

    /**
     * 递归规范化 JSON object key；数组按契约顺序保留，避免 enum/required 语义被打乱。
     */
    private static JsonNode canonicalize(JsonNode node) {
        if (node == null || node.isNull() || node.isValueNode()) {
            return node;
        }
        if (node.isArray()) {
            ArrayNode arrayNode = JsonNodeFactory.instance.arrayNode();
            node.forEach(child -> arrayNode.add(canonicalize(child)));
            return arrayNode;
        }
        ObjectNode objectNode = JsonNodeFactory.instance.objectNode();
        Map<String, JsonNode> sortedFields = new TreeMap<>();
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        fields.forEachRemaining(entry -> sortedFields.put(entry.getKey(), entry.getValue()));
        List<Map.Entry<String, JsonNode>> entries = new ArrayList<>(sortedFields.entrySet());
        entries.sort(Comparator.comparing(Map.Entry::getKey));
        for (Map.Entry<String, JsonNode> entry : entries) {
            objectNode.set(entry.getKey(), canonicalize(entry.getValue()));
        }
        return objectNode;
    }
}
