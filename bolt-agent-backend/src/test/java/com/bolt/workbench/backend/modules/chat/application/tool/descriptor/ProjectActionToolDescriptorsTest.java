package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ProjectActionToolDescriptorsTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * project_write_file schema 必须严格包含版本、写入操作、路径与完整内容字段。
     */
    @Test
    void shouldExposeStrictWriteFileSchema() throws Exception {
        JsonNode root = objectMapper.readTree(ProjectActionToolDescriptors.WRITE_FILE.getParameterSchemaJson());

        assertEquals("object", root.get("type").asText());
        assertFalse(root.get("additionalProperties").asBoolean());
        assertEquals(ProjectActionToolDescriptors.SCHEMA_VERSION,
                root.at("/properties/schemaVersion/enum/0").asText());
        assertEquals("write", root.at("/properties/operation/enum/0").asText());
        assertEquals(
                "[\"schemaVersion\",\"filePath\",\"operation\",\"content\"]",
                root.get("required").toString());
        assertEquals(ProjectActionToolDescriptors.SCHEMA_VERSION,
                ProjectActionToolDescriptors.WRITE_FILE.getSchemaVersion());
        assertNotNull(ProjectActionToolDescriptors.WRITE_FILE.getSchemaHash());
    }

    /**
     * project_run_command schema 不包含 requiresApproval，审批策略只能由后端控制。
     */
    @Test
    void shouldExposeStrictRunCommandSchemaWithoutApprovalParameter() throws Exception {
        JsonNode root = objectMapper.readTree(ProjectActionToolDescriptors.RUN_COMMAND.getParameterSchemaJson());

        assertFalse(root.get("additionalProperties").asBoolean());
        assertEquals(ProjectActionToolDescriptors.SCHEMA_VERSION,
                root.at("/properties/schemaVersion/enum/0").asText());
        assertEquals("[\"schemaVersion\",\"command\"]", root.get("required").toString());
        assertTrue(root.at("/properties/requiresApproval").isMissingNode());
    }

    /**
     * manifest schema 必须要求 requiredFiles string array，保证完成门禁来源是显式结构化声明。
     */
    @Test
    void shouldExposeStrictManifestSchema() throws Exception {
        JsonNode root = objectMapper.readTree(ProjectActionToolDescriptors.DECLARE_MANIFEST.getParameterSchemaJson());

        assertFalse(root.get("additionalProperties").asBoolean());
        assertEquals(ProjectActionToolDescriptors.SCHEMA_VERSION,
                root.at("/properties/schemaVersion/enum/0").asText());
        assertEquals("array", root.at("/properties/requiredFiles/type").asText());
        assertEquals("string", root.at("/properties/requiredFiles/items/type").asText());
        assertEquals("[\"schemaVersion\",\"requiredFiles\"]", root.get("required").toString());
    }

    /**
     * schema hash 先规范化 JSON 再计算，字段顺序变化不应改变 hash。
     */
    @Test
    void shouldGenerateStableHashForReorderedObjectFields() {
        String first = "{\"type\":\"object\",\"additionalProperties\":false,\"properties\":{\"x\":{\"type\":\"string\"}},\"required\":[\"x\"]}";
        String second = "{\"required\":[\"x\"],\"properties\":{\"x\":{\"type\":\"string\"}},\"additionalProperties\":false,\"type\":\"object\"}";

        assertEquals(ProjectActionToolDescriptors.schemaHash(first), ProjectActionToolDescriptors.schemaHash(second));
    }
}
