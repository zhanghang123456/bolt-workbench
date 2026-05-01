package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InMemoryPromptTemplateRepositoryTest {

    private final InMemoryPromptTemplateRepository repository = new InMemoryPromptTemplateRepository();

    @Test
    void shouldContainEnhancerSystemTemplate() {
        PromptTemplate template = repository.getRequired(PromptTemplates.ENHANCER_SYSTEM_ID);

        assertEquals("enhancer.system", template.getId().value());
        assertTrue(template.getContent().contains("ONLY contain the enhanced prompt text"));
        assertFalse(template.getContent().contains("JSON"));
    }

    @Test
    void shouldContainEnhancerUserTemplate() {
        PromptTemplate template = repository.getRequired(PromptTemplates.ENHANCER_USER_ID);

        assertEquals("enhancer.user", template.getId().value());
        assertTrue(template.getContent().contains("[Model: {{model}}]"));
        assertTrue(template.getContent().contains("[Provider: {{provider}}]"));
        assertTrue(template.getContent().contains("<original_prompt>"));
        assertFalse(template.getContent().contains("JSON"));
    }

    @Test
    void shouldThrowClearExceptionWhenTemplateMissing() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> repository.getRequired(com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId.of("missing.template")));

        assertEquals("Required prompt template not found: missing.template", exception.getMessage());
    }

    @Test
    void shouldContainContextChatSummaryTemplate() {
        PromptTemplate template = repository.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY);

        assertEquals("context.chat-summary", template.getId().value());
        assertTrue(template.getContent().contains("# Project Overview"));
        assertTrue(template.getContent().contains("# Next Actions"));
    }

    @Test
    void shouldContainContextFileSelectionTemplate() {
        PromptTemplate template = repository.getRequired(ContextPromptTemplateIds.FILE_SELECTION);

        assertEquals("context.file-selection", template.getId().value());
        assertTrue(template.getContent().contains("<updateContextBuffer>"));
        assertTrue(template.getContent().contains("<includeFile path=\"path/to/file\"/>"));
        assertTrue(template.getContent().contains("<excludeFile path=\"path/to/file\"/>"));
    }
}
