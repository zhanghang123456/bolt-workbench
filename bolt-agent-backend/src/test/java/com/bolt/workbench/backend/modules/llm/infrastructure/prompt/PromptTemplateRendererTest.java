package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PromptTemplateRendererTest {

    private final PromptTemplateRenderer renderer = new PromptTemplateRenderer();

    @Test
    void shouldRenderEnhancerUserTemplateWithRequiredVariables() {
        PromptTemplate template = PromptTemplates.builtIns().stream()
                .filter(item -> item.getId().equals(PromptTemplates.ENHANCER_USER_ID))
                .findFirst()
                .orElseThrow();

        String rendered = renderer.render(template, Map.of(
                "model", "gpt-5",
                "provider", "OpenAI",
                "message", "Refine this prompt"));

        assertTrue(rendered.contains("[Model: gpt-5]"));
        assertTrue(rendered.contains("[Provider: OpenAI]"));
        assertTrue(rendered.contains("<original_prompt>\nRefine this prompt\n</original_prompt>"));
        assertTrue(rendered.contains("ONLY contain the enhanced prompt text"));
    }

    @Test
    void shouldThrowWhenVariableMissing() {
        PromptTemplate template = new PromptTemplate(PromptTemplates.ENHANCER_USER_ID, null, "{{model}} {{provider}}");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(template, Map.of("model", "gpt-5")));

        assertEquals("Missing prompt template variable: provider", exception.getMessage());
    }

    @Test
    void shouldThrowWhenVariableIsNull() {
        PromptTemplate template = new PromptTemplate(PromptTemplates.ENHANCER_USER_ID, null, "{{model}}");
        Map<String, Object> variables = new HashMap<>();
        variables.put("model", null);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(template, variables));

        assertEquals("Prompt template variable must not be null: model", exception.getMessage());
    }

    @Test
    void shouldThrowWhenTemplateContentIsEmpty() {
        PromptTemplate template = new PromptTemplate(PromptTemplates.ENHANCER_USER_ID, null, " ");

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> renderer.render(template, Map.of()));

        assertEquals("Prompt template content must not be empty", exception.getMessage());
    }

    @Test
    void shouldRenderContextFileSelectionTemplateWithRequiredVariables() {
        PromptTemplate template = PromptTemplates.builtIns().stream()
                .filter(item -> item.getId().equals(ContextPromptTemplateIds.FILE_SELECTION))
                .findFirst()
                .orElseThrow();

        String rendered = renderer.render(template, Map.of(
                "availableFilePaths", "- /home/project/src/App.tsx",
                "currentContextBuffer", "<boltArtifact id=\"code-content\" title=\"Code Content\" />"));

        assertTrue(rendered.contains("<updateContextBuffer>"));
        assertTrue(rendered.contains("<includeFile path=\"path/to/file\"/>"));
        assertTrue(rendered.contains("<excludeFile path=\"path/to/file\"/>"));
        assertTrue(rendered.contains("- /home/project/src/App.tsx"));
    }
}
