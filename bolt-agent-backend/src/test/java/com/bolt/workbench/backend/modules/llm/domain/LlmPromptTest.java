package com.bolt.workbench.backend.modules.llm.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LlmPromptTest {

    @Test
    void shouldRejectBlankSingleUserMessage() {
        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> LlmPrompt.singleUserMessage("system", " "));

        assertEquals("LLM prompt message content must not be empty", exception.getMessage());
    }
}
