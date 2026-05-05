package com.bolt.workbench.backend.modules.llm.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PromptTemplateTypeTest {

    @Test
    void shouldContainVersioningContractTypesAndLegacyTypes() {
        assertThat(PromptTemplateType.values()).contains(
                PromptTemplateType.SYSTEM,
                PromptTemplateType.USER,
                PromptTemplateType.CHAT_SYSTEM,
                PromptTemplateType.CHAT_CONTINUATION,
                PromptTemplateType.PROMPT_ENHANCER,
                PromptTemplateType.LLM_DIRECT_CALL,
                PromptTemplateType.CONTEXT_SUMMARY,
                PromptTemplateType.CONTEXT_FILE_SELECTION,
                PromptTemplateType.CONTEXT_BUFFER_UPDATE);
    }
}
