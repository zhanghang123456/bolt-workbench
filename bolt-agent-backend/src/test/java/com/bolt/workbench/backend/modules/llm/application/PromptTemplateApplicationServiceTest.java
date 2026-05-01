package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplateRenderer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptTemplateApplicationServiceTest {

    private final PromptTemplateApplicationService service = new PromptTemplateApplicationService(
            new InMemoryPromptTemplateRepository(),
            new PromptTemplateRenderer());

    @Test
    void shouldReturnEnhancerSystemPromptMatchingLegacyContract() {
        String systemPrompt = service.getEnhancerSystemPrompt();

        assertTrue(systemPrompt.contains("senior software principal architect"));
        assertTrue(systemPrompt.contains("ONLY contain the enhanced prompt text"));
        assertFalse(systemPrompt.contains("JSON"));
        assertFalse(systemPrompt.contains("```"));
    }

    @Test
    void shouldRenderEnhancerUserPromptMatchingLegacyContract() {
        String rendered = service.renderEnhancerUserPrompt("claude-3-5-sonnet", "Anthropic", "Improve my task prompt");

        assertTrue(rendered.contains("[Model: claude-3-5-sonnet]"));
        assertTrue(rendered.contains("[Provider: Anthropic]"));
        assertTrue(rendered.contains("<original_prompt>\nImprove my task prompt\n</original_prompt>"));
        assertTrue(rendered.contains("ONLY contain the enhanced prompt text"));
    }

    @Test
    void shouldExposeRepositoryExceptionForMissingTemplate() {
        IllegalArgumentException exception = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> service.render(com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId.of("missing"), java.util.Map.of()));

        assertEquals("Required prompt template not found: missing", exception.getMessage());
    }
}
