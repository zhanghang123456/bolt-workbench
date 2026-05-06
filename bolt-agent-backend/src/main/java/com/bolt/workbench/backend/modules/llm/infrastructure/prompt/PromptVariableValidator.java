package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Prompt 变量契约校验：required 缺失或 null 时抛统一业务异常。
 */
public class PromptVariableValidator {

    private final PromptVariableSchemaParser schemaParser;

    public PromptVariableValidator(PromptVariableSchemaParser schemaParser) {
        this.schemaParser = schemaParser;
    }

    public void validate(Map<String, Object> schema, Map<String, Object> variables) {
        Map<String, Object> safeVariables = variables == null ? Map.of() : variables;
        List<String> missing = schemaParser.requiredVariables(schema).stream()
                .filter(name -> !safeVariables.containsKey(name) || safeVariables.get(name) == null)
                .toList();
        if (!missing.isEmpty()) {
            Map<String, Object> details = new LinkedHashMap<>();
            details.put("missingVariables", missing);
            throw new BizException(
                    ErrorCodes.PROMPT_RENDER_VARIABLE_MISSING,
                    "Missing required prompt variables: " + missing,
                    details);
        }
    }
}
