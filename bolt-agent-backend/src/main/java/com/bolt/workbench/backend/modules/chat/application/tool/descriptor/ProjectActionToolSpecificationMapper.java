package com.bolt.workbench.backend.modules.chat.application.tool.descriptor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 将内部 ProjectActionToolDescriptor 映射为 LangChain4j ToolSpecification。
 * 仅涉及纯函数映射，不产生任何外部调用或状态，供灰度闸门下发 native tool spec 使用。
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
        // 底层 ToolSpecification builder 仅需名称 + 可选 description + parameters，这里统一结构。
        ToolSpecification.Builder builder = ToolSpecification.builder().name(name);
        JsonObjectSchema parameters = buildParameters(descriptor);
        String description = resolveDescription(parameters, name);
        if (description != null && !description.isBlank()) {
            builder.description(description);
        }
        if (parameters != null) {
            builder.parameters(parameters);
        }
        return builder.build();
    }

    /**
     * 解析最小 JSON Schema：仅识别 object/properties/required/description，不支持复杂嵌套以避免越界。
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
        Map<String, JsonNode> propertyNodes = collectProperties(root);
        Map<String, JsonStringSchema> stringProperties = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> entry : propertyNodes.entrySet()) {
            stringProperties.put(entry.getKey(), buildStringProperty(entry.getValue()));
        }
        if (!stringProperties.isEmpty()) {
            // langchain4j 1.13: addProperties(Map<String, JsonSchemaElement>) 保持插入顺序。
            paramsBuilder.addProperties(new LinkedHashMap<>(stringProperties));
        }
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
        return paramsBuilder.build();
    }

    /**
     * 以插入顺序提取 properties 节点下的字段，便于后续生成稳定的 schema 顺序。
     */
    private Map<String, JsonNode> collectProperties(JsonNode root) {
        Map<String, JsonNode> properties = new LinkedHashMap<>();
        JsonNode propsNode = root.get("properties");
        if (propsNode == null || !propsNode.isObject()) {
            return properties;
        }
        propsNode.fields().forEachRemaining(entry -> properties.put(entry.getKey(), entry.getValue()));
        return properties;
    }

    /**
     * 灰度阶段只支持字符串参数；如果 schema 为其他类型也先降级为 string 以避免上游调用中断。
     */
    private JsonStringSchema buildStringProperty(JsonNode propertyNode) {
        JsonStringSchema.Builder builder = JsonStringSchema.builder();
        if (propertyNode != null && propertyNode.isObject()) {
            JsonNode description = propertyNode.get("description");
            if (description != null && description.isTextual()) {
                builder.description(description.asText());
            }
        }
        return builder.build();
    }

    /**
     * 优先复用 schema description，仅在为空时才后退到占位语义。
     */
    private String resolveDescription(JsonObjectSchema parameters, String name) {
        if (parameters != null) {
            String fromSchema = parameters.description();
            if (fromSchema != null && !fromSchema.isBlank()) {
                return fromSchema;
            }
        }
        return DEFAULT_DESCRIPTION_PREFIX + name;
    }
}
