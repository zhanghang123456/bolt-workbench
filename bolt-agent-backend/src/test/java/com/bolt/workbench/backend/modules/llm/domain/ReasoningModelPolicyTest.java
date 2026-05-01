package com.bolt.workbench.backend.modules.llm.domain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReasoningModelPolicyTest {

    private final ReasoningModelPolicy policy = new ReasoningModelPolicy();

    @Test
    void shouldMatchReasoningModels() {
        assertTrue(policy.isReasoningModel("o1-preview"));
        assertTrue(policy.isReasoningModel("o3-mini"));
        assertTrue(policy.isReasoningModel("gpt-5"));
        assertFalse(policy.isReasoningModel("gpt-4o"));
    }

    @Test
    void shouldNormalizeReasoningModelOptions() {
        LlmExecutionOptions normalized = policy.normalize(
                "o1-preview",
                TokenLimitPolicy.ResolvedTokenLimit.builder()
                        .requestedTokens(8192)
                        .modelContextWindow(128000)
                        .completionLimit(8192)
                        .build(),
                LlmExecutionOptions.builder().toolChoiceNone(null).build(),
                true);

        assertEquals(1D, normalized.getTemperature());
        assertNull(normalized.getMaxTokens());
        assertEquals(8192, normalized.getMaxCompletionTokens());
        assertTrue(normalized.getToolChoiceNone());
        assertTrue(normalized.getReasoningModel());
        assertTrue(normalized.getStreamOutput());
    }

    @Test
    void shouldNormalizeNonReasoningModelOptions() {
        LlmExecutionOptions normalized = policy.normalize(
                "gpt-4o",
                TokenLimitPolicy.ResolvedTokenLimit.builder()
                        .requestedTokens(4096)
                        .modelContextWindow(128000)
                        .completionLimit(4096)
                        .build(),
                LlmExecutionOptions.builder().toolChoiceNone(Boolean.FALSE).build(),
                false);

        assertEquals(0D, normalized.getTemperature());
        assertEquals(4096, normalized.getMaxTokens());
        assertNull(normalized.getMaxCompletionTokens());
        assertFalse(normalized.getToolChoiceNone());
        assertFalse(normalized.getReasoningModel());
        assertFalse(normalized.getStreamOutput());
    }
}
