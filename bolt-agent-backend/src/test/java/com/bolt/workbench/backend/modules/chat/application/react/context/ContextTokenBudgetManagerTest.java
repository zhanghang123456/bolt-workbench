package com.bolt.workbench.backend.modules.chat.application.react.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.react.LlmToolHistoryCompactor;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Field;
import java.util.List;
import org.junit.jupiter.api.Test;

class ContextTokenBudgetManagerTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void belowTriggerDoesNotCompact() throws Exception {
        ContextTokenBudgetManager manager = manager(prompt -> 10L);
        setField(manager, "maxModelContextTokens", 1000L);
        setField(manager, "compactionTriggerTokens", 500L);
        setField(manager, "compactionTriggerRatio", 0.75d);

        LlmPrompt prompt = promptWithWriteContent("small");
        ContextBudgetResult result = manager.preparePrompt(prompt);

        assertSame(prompt, result.prompt());
        assertFalse(result.decision().compactionTriggered());
    }

    @Test
    void aboveTriggerCompacts() throws Exception {
        ContextTokenBudgetManager manager = manager(prompt -> 1000L);
        setField(manager, "maxModelContextTokens", 1000L);
        setField(manager, "compactionTriggerTokens", 100L);
        setField(manager, "compactionTriggerRatio", 0.75d);
        setField(manager, "recentToolArgsMaxBytes", 16);

        LlmPrompt prompt = promptWithWriteContent("x".repeat(64));
        ContextBudgetResult result = manager.preparePrompt(prompt);

        assertTrue(result.decision().compactionTriggered());
        assertNotSame(prompt, result.prompt());
        JsonNode node = objectMapper.readTree(result.prompt().getMessages().get(0).getToolCalls().get(0).getArgumentsJson());
        assertFalse(node.has("content"));
        assertTrue(node.has("contentHash"));
    }

    @Test
    void effectiveTriggerUsesMinOfConfiguredAndRatioTokens() throws Exception {
        ContextTokenBudgetManager manager = manager(prompt -> 60L);
        setField(manager, "maxModelContextTokens", 100L);
        setField(manager, "compactionTriggerTokens", 80L);
        setField(manager, "compactionTriggerRatio", 0.5d);

        ContextBudgetResult result = manager.preparePrompt(promptWithWriteContent("small"));

        assertEquals(50L, result.decision().effectiveTriggerTokens());
        assertTrue(result.decision().compactionTriggered());
    }

    private ContextTokenBudgetManager manager(ContextTokenEstimator estimator) {
        return new ContextTokenBudgetManager(estimator, new LlmToolHistoryCompactor(objectMapper));
    }

    private LlmPrompt promptWithWriteContent(String content) {
        return new LlmPrompt(
                "system",
                List.of(LlmPromptMessage.assistantToolCalls(
                        null,
                        List.of(LlmToolCall.builder()
                                .toolCallId("call-1")
                                .toolName("project_write_file")
                                .argumentsJson("""
                                        {"filePath":"src/App.tsx","content":"%s"}
                                        """.formatted(content))
                                .build()))));
    }

    private void setField(Object target, String fieldName, Object value) throws Exception {
        Field field = ContextTokenBudgetManager.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }
}
