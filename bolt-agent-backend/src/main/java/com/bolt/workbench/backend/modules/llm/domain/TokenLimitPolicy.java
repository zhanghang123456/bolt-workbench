package com.bolt.workbench.backend.modules.llm.domain;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.LlmPolicyConfig;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;

import java.util.Locale;
import java.util.Map;

/**
 * 复用 legacy token limit 规则，统一处理 completion limit、请求 token 与上限校验。
 */
@RequiredArgsConstructor
public class TokenLimitPolicy {

    private final LlmPolicyConfig config;

    public int resolveCompletionLimit(ModelInfo modelInfo) {
        Integer modelCompletionLimit = modelInfo == null ? null : modelInfo.getMaxCompletionTokens();
        if (modelCompletionLimit != null && modelCompletionLimit > 0) {
            return modelCompletionLimit;
        }

        Integer providerCompletionLimit = resolveProviderCompletionLimit(modelInfo == null ? null : modelInfo.getProvider());
        if (providerCompletionLimit != null && providerCompletionLimit > 0) {
            return providerCompletionLimit;
        }

        return Math.min(resolveMaxTokens(), resolveFallbackCompletionTokenCap());
    }

    /**
     * requested tokens 优先读取显式传入值；缺失时回退到 completion limit，保持 bolt.diy 旧行为。
     */
    public int resolveRequestedTokens(ModelInfo modelInfo, LlmExecutionOptions requestedOptions) {
        if (requestedOptions != null) {
            Integer requestedCompletionTokens = requestedOptions.getMaxCompletionTokens();
            if (requestedCompletionTokens != null && requestedCompletionTokens > 0) {
                return requestedCompletionTokens;
            }
            Integer requestedMaxTokens = requestedOptions.getMaxTokens();
            if (requestedMaxTokens != null && requestedMaxTokens > 0) {
                return requestedMaxTokens;
            }
        }
        return resolveCompletionLimit(modelInfo);
    }

    public ResolvedTokenLimit validateAndResolve(ModelInfo modelInfo, LlmExecutionOptions requestedOptions) {
        int requestedTokens = resolveRequestedTokens(modelInfo, requestedOptions);
        int modelContextWindow = resolveModelContextWindow(modelInfo);
        int completionLimit = resolveCompletionLimit(modelInfo);

        if (requestedTokens > modelContextWindow) {
            throw new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "Requested tokens (" + requestedTokens + ") exceed model's context window (" + modelContextWindow + "). Please reduce your request size.",
                    Map.of(
                            "model", modelInfo == null ? null : modelInfo.getName(),
                            "provider", modelInfo == null ? null : modelInfo.getProvider(),
                            "requestedTokens", requestedTokens,
                            "modelContextWindow", modelContextWindow));
        }

        if (requestedTokens > completionLimit) {
            throw new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "Requested tokens (" + requestedTokens + ") exceed model's completion limit (" + completionLimit + "). Consider using a model with higher token limits.",
                    Map.of(
                            "model", modelInfo == null ? null : modelInfo.getName(),
                            "provider", modelInfo == null ? null : modelInfo.getProvider(),
                            "requestedTokens", requestedTokens,
                            "completionLimit", completionLimit));
        }

        return ResolvedTokenLimit.builder()
                .requestedTokens(requestedTokens)
                .modelContextWindow(modelContextWindow)
                .completionLimit(completionLimit)
                .build();
    }

    private Integer resolveProviderCompletionLimit(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            return null;
        }
        Map<String, Integer> completionLimits = config.getCompletionLimits();
        if (completionLimits == null || completionLimits.isEmpty()) {
            return null;
        }

        Integer exactMatch = completionLimits.get(providerName);
        if (exactMatch != null) {
            return exactMatch;
        }

        String normalizedProviderName = normalizeProviderKey(providerName);
        return completionLimits.entrySet().stream()
                .filter(entry -> normalizeProviderKey(entry.getKey()).equals(normalizedProviderName))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private int resolveModelContextWindow(ModelInfo modelInfo) {
        Integer modelMaxTokens = modelInfo == null ? null : modelInfo.getMaxTokenAllowed();
        return modelMaxTokens != null && modelMaxTokens > 0 ? modelMaxTokens : resolveMaxTokens();
    }

    private int resolveMaxTokens() {
        return config.getMaxTokens() == null || config.getMaxTokens() <= 0 ? 128000 : config.getMaxTokens();
    }

    private int resolveFallbackCompletionTokenCap() {
        return config.getFallbackCompletionTokenCap() == null || config.getFallbackCompletionTokenCap() <= 0
                ? 16384
                : config.getFallbackCompletionTokenCap();
    }

    private String normalizeProviderKey(String providerName) {
        return providerName.replaceAll("[^a-zA-Z0-9]", "").toLowerCase(Locale.ROOT);
    }

    @Value
    @Builder
    public static class ResolvedTokenLimit {
        int requestedTokens;
        int modelContextWindow;
        int completionLimit;
    }
}
