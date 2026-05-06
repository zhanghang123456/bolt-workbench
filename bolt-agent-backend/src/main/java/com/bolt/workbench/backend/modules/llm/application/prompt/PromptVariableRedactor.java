package com.bolt.workbench.backend.modules.llm.application.prompt;

import java.util.Map;

/**
 * Prompt 变量脱敏器。
 */
public interface PromptVariableRedactor {

    Map<String, Object> redact(Map<String, Object> variables);
}
