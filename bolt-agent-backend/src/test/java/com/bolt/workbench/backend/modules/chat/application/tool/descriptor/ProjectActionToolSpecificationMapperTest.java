package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;

class ProjectActionToolSpecificationMapperTest {

    private ProjectActionToolSpecificationMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new ProjectActionToolSpecificationMapper(new ObjectMapper());
    }

    @Test
    void shouldMapWriteFileDescriptor() {
        ToolSpecification spec = mapper.toSpecification(ProjectActionToolDescriptors.WRITE_FILE);

        assertNotNull(spec);
        assertEquals(ProjectActionToolDescriptors.WRITE_FILE.getName(), spec.name());
        assertTrue(spec.description() != null && !spec.description().isBlank(),
                "description must be present (schema description or fallback prefix)");
        JsonObjectSchema params = (JsonObjectSchema) spec.parameters();
        assertNotNull(params);
        assertTrue(params.properties().containsKey("filePath"));
        assertTrue(params.properties().containsKey("schemaVersion"));
        assertTrue(params.properties().containsKey("operation"));
        assertTrue(params.properties().containsKey("content"));
        assertEquals(List.of("schemaVersion", "filePath", "operation", "content"), params.required());
        assertEquals(false, params.additionalProperties());
        JsonEnumSchema schemaVersion = (JsonEnumSchema) params.properties().get("schemaVersion");
        JsonEnumSchema operation = (JsonEnumSchema) params.properties().get("operation");
        assertEquals(List.of(ProjectActionToolDescriptors.SCHEMA_VERSION), schemaVersion.enumValues());
        assertEquals(List.of("write"), operation.enumValues());
        assertEquals(ProjectActionToolDescriptors.SCHEMA_VERSION, spec.metadata().get("schemaVersion"));
        assertEquals(ProjectActionToolDescriptors.WRITE_FILE.getSchemaHash(), spec.metadata().get("schemaHash"));
        assertTrue(!spec.metadata().containsKey("strict") && !spec.metadata().containsKey("strictMode"));
    }

    @Test
    void shouldMapRunCommandDescriptor() {
        ToolSpecification spec = mapper.toSpecification(ProjectActionToolDescriptors.RUN_COMMAND);

        assertEquals(ProjectActionToolDescriptors.RUN_COMMAND.getName(), spec.name());
        JsonObjectSchema params = (JsonObjectSchema) spec.parameters();
        assertNotNull(params);
        assertTrue(params.properties().containsKey("schemaVersion"));
        assertTrue(params.properties().containsKey("command"));
        assertEquals(List.of("schemaVersion", "command"), params.required());
        assertEquals(false, params.additionalProperties());
    }

    @Test
    void shouldMapManifestDescriptor() {
        ToolSpecification spec = mapper.toSpecification(ProjectActionToolDescriptors.DECLARE_MANIFEST);

        assertEquals(ProjectActionToolDescriptors.DECLARE_MANIFEST.getName(), spec.name());
        JsonObjectSchema params = (JsonObjectSchema) spec.parameters();
        assertNotNull(params);
        assertTrue(params.properties().containsKey("requiredFiles"));
        assertEquals(List.of("schemaVersion", "requiredFiles"), params.required());
        JsonArraySchema requiredFiles = (JsonArraySchema) params.properties().get("requiredFiles");
        assertNotNull(requiredFiles.items());
        assertTrue(requiredFiles.items() instanceof dev.langchain4j.model.chat.request.json.JsonStringSchema);
    }

    @Test
    void shouldBatchMapMinimalSet() {
        List<ToolSpecification> specs = mapper.toSpecifications(ProjectActionToolDescriptors.BASIC_SET);

        assertEquals(ProjectActionToolDescriptors.BASIC_SET.size(), specs.size());
        assertEquals(
                ProjectActionToolDescriptors.BASIC_SET.get(0).getName(),
                specs.get(0).name());
    }

    @Test
    void shouldReturnEmptyListForNullOrEmptyInput() {
        assertTrue(mapper.toSpecifications(null).isEmpty());
        assertTrue(mapper.toSpecifications(Collections.emptyList()).isEmpty());
    }

    @Test
    void shouldRejectNullDescriptor() {
        assertThrows(IllegalArgumentException.class, () -> mapper.toSpecification(null));
    }

    @Test
    void shouldFallbackDescriptionWhenSchemaHasNone() {
        ProjectActionToolDescriptor descriptor = ProjectActionToolDescriptor.builder()
                .name("project_demo_action")
                .parameterSchemaJson("{\"type\":\"object\",\"properties\":{\"x\":{\"type\":\"string\"}},\"required\":[\"x\"]}")
                .build();

        ToolSpecification spec = mapper.toSpecification(descriptor);

        assertEquals("project_demo_action", spec.name());
        // 未提供 schema description 时应走占位语义。
        assertEquals("Project action: project_demo_action", spec.description());
    }

    @Test
    void shouldReturnNullParametersWhenSchemaJsonBlank() {
        ProjectActionToolDescriptor descriptor = ProjectActionToolDescriptor.builder()
                .name("project_blank_action")
                .parameterSchemaJson("")
                .build();

        ToolSpecification spec = mapper.toSpecification(descriptor);

        assertEquals("project_blank_action", spec.name());
        assertNull(spec.parameters());
    }
}
