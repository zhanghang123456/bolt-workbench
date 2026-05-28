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
 * ProjectAction native tool calling 冻结的基础工具集合。
 * Schema 与契约索引保持一致，运行时仍必须经过 ProjectActionValidator。
 */
public final class ProjectActionToolDescriptors {

    /** 当前工具参数 schema 版本，所有 ProjectAction native tool 参数必须携带。 */
    public static final String SCHEMA_VERSION = "project-action.v1";

    /** 文件写入工具名，须与 T01 ProjectAction v1 契约的 file action 对齐。 */
    public static final String PROJECT_WRITE_FILE = "project_write_file";

    /** 命令执行工具名，须与 T01 ProjectAction v1 契约的 shell action 对齐。 */
    public static final String PROJECT_RUN_COMMAND = "project_run_command";

    /** 构建计划声明工具名，要求模型先显式声明本轮必须完成的文件集合。 */
    public static final String PROJECT_DECLARE_MANIFEST = "project_declare_manifest";

    /** 文件写入工具严格参数 schema：只允许写完整文件内容，不允许 append/patch。 */
    public static final String PROJECT_WRITE_FILE_SCHEMA_JSON =
            """
            {
              "type": "object",
              "description": "Create or replace a project file with complete text content.",
              "additionalProperties": false,
              "properties": {
                "schemaVersion": {
                  "type": "string",
                  "description": "ProjectAction tool schema version.",
                  "enum": ["project-action.v1"]
                },
                "filePath": {
                  "type": "string",
                  "description": "Workspace-relative file path to create or replace."
                },
                "operation": {
                  "type": "string",
                  "description": "File operation. The first native ProjectAction phase only supports write.",
                  "enum": ["write"]
                },
                "content": {
                  "type": "string",
                  "description": "Complete text file content without markdown fences or explanations."
                }
              },
              "required": ["schemaVersion", "filePath", "operation", "content"]
            }
            """;

    /** 命令建议工具严格参数 schema：审批策略由后端决定，不由模型参数决定。 */
    public static final String PROJECT_RUN_COMMAND_SCHEMA_JSON =
            """
            {
              "type": "object",
              "description": "Suggest a project workspace command for the user to run.",
              "additionalProperties": false,
              "properties": {
                "schemaVersion": {
                  "type": "string",
                  "description": "ProjectAction tool schema version.",
                  "enum": ["project-action.v1"]
                },
                "command": {
                  "type": "string",
                  "description": "Project workspace command suggestion."
                }
              },
              "required": ["schemaVersion", "command"]
            }
            """;

    /** 构建计划声明 schema：要求模型先给出 required files，再进入文件写入。 */
    public static final String PROJECT_DECLARE_MANIFEST_SCHEMA_JSON =
            """
            {
              "type": "object",
              "description": "Declare the required workspace files that must exist before the build run can be considered complete.",
              "additionalProperties": false,
              "properties": {
                "schemaVersion": {
                  "type": "string",
                  "description": "ProjectAction tool schema version.",
                  "enum": ["project-action.v1"]
                },
                "requiredFiles": {
                  "type": "array",
                  "description": "Workspace-relative files that must be created or replaced in this build run.",
                  "items": {
                    "type": "string"
                  }
                }
              },
              "required": ["schemaVersion", "requiredFiles"]
            }
            """;

    /** project_write_file 工具描述符实例，包含稳定 schema hash。 */
    public static final ProjectActionToolDescriptor WRITE_FILE = ProjectActionToolDescriptor.builder()
            .name(PROJECT_WRITE_FILE)
            .description("Create or replace a project file with complete text content.")
            .schemaVersion(SCHEMA_VERSION)
            .parameterSchemaJson(PROJECT_WRITE_FILE_SCHEMA_JSON)
            .schemaHash(schemaHash(PROJECT_WRITE_FILE_SCHEMA_JSON))
            .build();

    /** project_run_command 工具描述符实例，包含稳定 schema hash。 */
    public static final ProjectActionToolDescriptor RUN_COMMAND = ProjectActionToolDescriptor.builder()
            .name(PROJECT_RUN_COMMAND)
            .description("Suggest a project workspace command for the user to run.")
            .schemaVersion(SCHEMA_VERSION)
            .parameterSchemaJson(PROJECT_RUN_COMMAND_SCHEMA_JSON)
            .schemaHash(schemaHash(PROJECT_RUN_COMMAND_SCHEMA_JSON))
            .build();

    /** 构建计划声明描述符实例，供后端完成门禁与 repair 续写使用。 */
    public static final ProjectActionToolDescriptor DECLARE_MANIFEST = ProjectActionToolDescriptor.builder()
            .name(PROJECT_DECLARE_MANIFEST)
            .description("Declare the required workspace files for the current build run before writing files.")
            .schemaVersion(SCHEMA_VERSION)
            .parameterSchemaJson(PROJECT_DECLARE_MANIFEST_SCHEMA_JSON)
            .schemaHash(schemaHash(PROJECT_DECLARE_MANIFEST_SCHEMA_JSON))
            .build();

    /** 当前阶段冻结的基础描述符集合，供 native mode resolver 下游引用。 */
    public static final List<ProjectActionToolDescriptor> BASIC_SET = List.of(DECLARE_MANIFEST, WRITE_FILE, RUN_COMMAND);

    /** 兼容旧测试和旧调用点的别名；新代码应引用 BASIC_SET。 */
    @Deprecated
    public static final List<ProjectActionToolDescriptor> MINIMAL_SET = BASIC_SET;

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
