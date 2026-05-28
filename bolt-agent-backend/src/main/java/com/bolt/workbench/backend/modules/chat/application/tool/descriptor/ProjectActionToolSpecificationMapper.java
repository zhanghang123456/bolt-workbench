package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 将内部 ProjectActionToolDescriptor 映射为 LangChain4j ToolSpecification。
 * 仅做 schema 子集映射，不产生外部调用，供 native tool mode 下发工具规格。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectActionToolSpecificationMapper {

    /** 在 schema 未提供 description 时，为 tool spec 提供足够语义的占位 description。 */
    private static final String DEFAULT_DESCRIPTION_PREFIX = "Project action: ";

    /** 共享 Jackson ObjectMapper 负责解析 parameterSchemaJson，避免每次重复创建。 */
    private final ObjectMapper objectMapper;

    /**
     * 将一组描述符批量映射为 ToolSpecification，null / 空集合一律返回空列表。
     */
    public List<ToolSpecification> toSpecifications(List<ProjectActionToolDescriptor> descriptors) {
        if (descriptors == null || descriptors.isEmpty()) {
            return Collections.emptyList();
        }
        List<ToolSpecification> specs = new ArrayList<>(descriptors.size());
        for (ProjectActionToolDescriptor descriptor : descriptors) {
            if (descriptor == null) {
                continue;
            }
            specs.add(toSpecification(descriptor));
        }
        return specs;
    }

    /**
     * 将单个描述符映射为 ToolSpecification：parameterSchemaJson 仅需是最小 JSON Schema 子集。
     */
    public ToolSpecification toSpecification(ProjectActionToolDescriptor descriptor) {
        if (descriptor == null) {
            throw new IllegalArgumentException("descriptor is required");
        }
        String name = descriptor.getName();
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("descriptor.name is required");
        }
        // 底层 ToolSpecification builder 接收 description/parameters/metadata，schema hash 只放 metadata 供观测。
        ToolSpecification.Builder builder = ToolSpecification.builder().name(name);
        JsonObjectSchema parameters = buildParameters(descriptor);
        String description = resolveDescription(descriptor, parameters, name);
        if (description != null && !description.isBlank()) {
            builder.description(description);
        }
        if (parameters != null) {
            builder.parameters(parameters);
        }
        if (descriptor.getSchemaVersion() != null) {
            builder.addMetadata("schemaVersion", descriptor.getSchemaVersion());
        }
        if (descriptor.getSchemaHash() != null) {
            builder.addMetadata("schemaHash", descriptor.getSchemaHash());
        }
        return builder.build();
    }

    /**
     * 解析 ProjectAction JSON Schema 子集：object、string、enum、required、description 与 additionalProperties。
     */
    private JsonObjectSchema buildParameters(ProjectActionToolDescriptor descriptor) {
        String schemaJson = descriptor.getParameterSchemaJson();
        if (schemaJson == null || schemaJson.isBlank()) {
            return null;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(schemaJson);
        } catch (Exception ex) {
            log.warn("failed to parse parameterSchemaJson for tool '{}': {}", descriptor.getName(), ex.getMessage());
            return null;
        }
        if (root == null || !root.isObject()) {
            return null;
        }
        JsonObjectSchema.Builder paramsBuilder = JsonObjectSchema.builder();
        JsonNode descriptionNode = root.get("description");
        if (descriptionNode != null && descriptionNode.isTextual()) {
            paramsBuilder.description(descriptionNode.asText());
        }
        addProperties(paramsBuilder, root);
        JsonNode requiredNode = root.get("required");
        if (requiredNode != null && requiredNode.isArray()) {
            List<String> required = new ArrayList<>();
            requiredNode.forEach(node -> {
                if (node != null && node.isTextual()) {
                    required.add(node.asText());
                }
            });
            if (!required.isEmpty()) {
                paramsBuilder.required(required);
            }
        }
        JsonNode additionalProperties = root.get("additionalProperties");
        if (additionalProperties != null && additionalProperties.isBoolean()) {
            paramsBuilder.additionalProperties(additionalProperties.asBoolean());
        }
        return paramsBuilder.build();
    }

    /**
     * 以 schema 声明顺序映射 properties；当前支持 string 与 string-array 两类字段。
     */
    private void addProperties(JsonObjectSchema.Builder paramsBuilder, JsonNode root) {
        JsonNode propsNode = root.get("properties");
        if (propsNode == null || !propsNode.isObject()) {
            return;
        }
        propsNode.fields().forEachRemaining(entry -> addProperty(paramsBuilder, entry.getKey(), entry.getValue()));
    }

    /**
     * 映射单个字段；manifest requiredFiles 需要 string array，其余当前仍限制为 string。
     */
    private void addProperty(JsonObjectSchema.Builder paramsBuilder, String name, JsonNode propertyNode) {
        if (propertyNode == null || !propertyNode.isObject()) {
            throw new IllegalArgumentException("tool property schema must be object: " + name);
        }
        JsonNode typeNode = propertyNode.get("type");
        String type = typeNode != null && typeNode.isTextual() ? typeNode.asText() : "string";
        String description = null;
        JsonNode descriptionNode = propertyNode.get("description");
        if (descriptionNode != null && descriptionNode.isTextual()) {
            description = descriptionNode.asText();
        }
        if ("array".equals(type)) {
            paramsBuilder.addProperty(name, buildStringArraySchema(name, propertyNode, description));
            return;
        }
        if (!"string".equals(type)) {
            throw new IllegalArgumentException("only string or string-array tool properties are supported: " + name);
        }
        List<String> enumValues = enumValues(propertyNode);
        if (!enumValues.isEmpty()) {
            paramsBuilder.addEnumProperty(name, enumValues, description);
            return;
        }
        JsonStringSchema.Builder builder = JsonStringSchema.builder();
        if (description != null && !description.isBlank()) {
            builder.description(description);
        }
        paramsBuilder.addProperty(name, builder.build());
    }

    /**
     * manifest requiredFiles 等数组字段当前只允许 string items，避免把复杂嵌套结构直接暴露给 provider。
     */
    private JsonArraySchema buildStringArraySchema(String name, JsonNode propertyNode, String description) {
        JsonNode itemsNode = propertyNode.get("items");
        String itemType = itemsNode != null && itemsNode.get("type") != null && itemsNode.get("type").isTextual()
                ? itemsNode.get("type").asText()
                : null;
        if (!"string".equals(itemType)) {
            throw new IllegalArgumentException("only string-array tool properties are supported: " + name);
        }
        JsonStringSchema.Builder itemBuilder = JsonStringSchema.builder();
        JsonArraySchema.Builder arrayBuilder = JsonArraySchema.builder().items(itemBuilder.build());
        if (description != null && !description.isBlank()) {
            arrayBuilder.description(description);
        }
        return arrayBuilder.build();
    }

    /**
     * 提取字符串 enum 值，保持 schema 中的枚举顺序供 provider 约束参数。
     */
    private List<String> enumValues(JsonNode propertyNode) {
        List<String> values = new ArrayList<>();
        if (propertyNode != null && propertyNode.isObject()) {
            JsonNode enumNode = propertyNode.get("enum");
            if (enumNode != null && enumNode.isArray()) {
                enumNode.forEach(node -> {
                    if (node != null && node.isTextual()) {
                        values.add(node.asText());
                    }
                });
            }
        }
        return values;
    }

    /**
     * 优先复用 schema description，仅在为空时才后退到占位语义。
     */
    private String resolveDescription(ProjectActionToolDescriptor descriptor, JsonObjectSchema parameters, String name) {
        if (descriptor.getDescription() != null && !descriptor.getDescription().isBlank()) {
            return descriptor.getDescription();
        }
        if (parameters != null) {
            String fromSchema = parameters.description();
            if (fromSchema != null && !fromSchema.isBlank()) {
                return fromSchema;
            }
        }
        return DEFAULT_DESCRIPTION_PREFIX + name;
    }
}
