package com.bolt.workbench.backend.modules.llm.domain;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.LlmPolicyConfig;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TokenLimitPolicyTest {

    @Test
    void shouldPreferModelMaxCompletionTokens() {
        TokenLimitPolicy policy = new TokenLimitPolicy(config(128000, 16384, Map.of("OpenAI", 4096)));
        ModelInfo modelInfo = new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 32000);

        assertEquals(32000, policy.resolveCompletionLimit(modelInfo));
    }

    @Test
    void shouldFallbackToProviderCompletionLimit() {
        TokenLimitPolicy policy = new TokenLimitPolicy(config(128000, 16384, Map.of("openai", 4096)));
        ModelInfo modelInfo = new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, null);

        assertEquals(4096, policy.resolveCompletionLimit(modelInfo));
    }

    @Test
    void shouldFallbackToMinOfMaxTokensAndCompletionCap() {
        TokenLimitPolicy policy = new TokenLimitPolicy(config(12000, 16384, Map.of()));
        ModelInfo modelInfo = new ModelInfo("custom-chat", "Custom", "CustomProvider", null, null);

        assertEquals(12000, policy.resolveCompletionLimit(modelInfo));
        assertEquals(12000, policy.resolveRequestedTokens(modelInfo, new LlmExecutionOptions()));
    }

    @Test
    void shouldThrowWhenRequestedTokensExceedModelContextWindow() {
        TokenLimitPolicy policy = new TokenLimitPolicy(config(128000, 16384, Map.of("OpenAI", 4096)));
        ModelInfo modelInfo = new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 2000, 4096);

        BizException exception = assertThrows(BizException.class, () -> policy.validateAndResolve(
                modelInfo,
                LlmExecutionOptions.builder().maxTokens(3000).build()));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
    }

    @Test
    void shouldThrowWhenRequestedTokensExceedCompletionLimit() {
        TokenLimitPolicy policy = new TokenLimitPolicy(config(128000, 16384, Map.of("OpenAI", 4096)));
        ModelInfo modelInfo = new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, null);

        BizException exception = assertThrows(BizException.class, () -> policy.validateAndResolve(
                modelInfo,
                LlmExecutionOptions.builder().maxTokens(5000).build()));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
    }

    private LlmPolicyConfig config(int maxTokens, int fallbackCap, Map<String, Integer> completionLimits) {
        LlmPolicyConfig config = new LlmPolicyConfig();
        config.setMaxTokens(maxTokens);
        config.setFallbackCompletionTokenCap(fallbackCap);
        config.setCompletionLimits(completionLimits);
        return config;
    }
}
