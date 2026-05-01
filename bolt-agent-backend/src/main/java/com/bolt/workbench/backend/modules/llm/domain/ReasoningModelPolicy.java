package com.bolt.workbench.backend.modules.llm.domain;

import lombok.NoArgsConstructor;

import java.util.regex.Pattern;

/**
 * 兼容 reasoning model 的 legacy 参数规则，统一决定温度和 token 字段落点。
 */
@NoArgsConstructor
public class ReasoningModelPolicy {

    private static final Pattern REASONING_MODEL_PATTERN = Pattern.compile("^(o1|o3|gpt-5)", Pattern.CASE_INSENSITIVE);

    public boolean isReasoningModel(String modelName) {
        return modelName != null && REASONING_MODEL_PATTERN.matcher(modelName).find();
    }

    /**
     * 将调用参数归一化成执行器可直接消费的最终 options，避免应用服务继续硬编码规则。
     */
    public LlmExecutionOptions normalize(
            String modelName,
            TokenLimitPolicy.ResolvedTokenLimit resolvedTokenLimit,
            LlmExecutionOptions requestedOptions,
            boolean streamOutput) {
        boolean reasoningModel = isReasoningModel(modelName);
        Boolean toolChoiceNone = requestedOptions == null || requestedOptions.getToolChoiceNone() == null
                ? Boolean.TRUE
                : requestedOptions.getToolChoiceNone();

        return LlmExecutionOptions.builder()
                .temperature(reasoningModel ? 1D : 0D)
                .maxTokens(reasoningModel ? null : resolvedTokenLimit.getRequestedTokens())
                .maxCompletionTokens(reasoningModel ? resolvedTokenLimit.getRequestedTokens() : null)
                .toolChoiceNone(toolChoiceNone)
                .reasoningModel(reasoningModel)
                .streamOutput(streamOutput)
                .build();
    }
}
