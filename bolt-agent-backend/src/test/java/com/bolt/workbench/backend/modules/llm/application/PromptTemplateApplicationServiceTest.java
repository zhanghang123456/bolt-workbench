package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.InMemoryPromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplateRenderer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PromptTemplateApplicationServiceTest {

    private final PromptTemplateApplicationService service = new PromptTemplateApplicationService(
            new InMemoryPromptTemplateRepository(),
            new PromptTemplateRenderer());

    @Test
    void shouldExposeRepositoryExceptionForMissingTemplate() {
        IllegalArgumentException exception = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> service.render(com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId.of("missing"), java.util.Map.of()));

        assertEquals("Required prompt template not found: missing", exception.getMessage());
    }
}
