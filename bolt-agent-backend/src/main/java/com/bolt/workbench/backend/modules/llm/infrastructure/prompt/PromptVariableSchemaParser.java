package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import java.util.List;
import java.util.Map;

/**
 * 解析 Prompt version.variableSchema 中的 required / optional 变量声明。
 */
public class PromptVariableSchemaParser {

    public List<String> requiredVariables(Map<String, Object> schema) {
        return stringList(schema == null ? null : schema.get("required"));
    }

    public List<String> optionalVariables(Map<String, Object> schema) {
        return stringList(schema == null ? null : schema.get("optional"));
    }

    @SuppressWarnings("unchecked")
    private List<String> stringList(Object value) {
        if (value == null) {
            return List.of();
        }
        if (value instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        if (value instanceof String text && !text.isBlank()) {
            return List.of(text);
        }
        return List.of();
    }
}
