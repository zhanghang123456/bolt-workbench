package com.bolt.workbench.backend.modules.llm.domain;

/**
 * Prompt 模板标识，统一收口模板 ID 的基础校验。
 */
public record PromptTemplateId(String value) {

    public PromptTemplateId {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Prompt template id must not be blank");
        }
    }

    public static PromptTemplateId of(String value) {
        return new PromptTemplateId(value);
    }
}
