package com.bolt.workbench.backend.modules.model.domain.provider;

import lombok.Builder;
import lombok.Value;

/**
 * 表示 Provider 的 fallback 策略。
 */
@Value
@Builder(toBuilder = true)
public class ProviderFallbackPolicy {

    Boolean enabled;
    String fallbackProvider;
    String fallbackModel;
    Boolean allowLegacyCredentialFallback;

    /**
     * 返回显式禁用的 fallback 配置，避免调用方用 null 表示多种语义。
     */
    public static ProviderFallbackPolicy disabled() {
        return ProviderFallbackPolicy.builder()
                .enabled(Boolean.FALSE)
                .allowLegacyCredentialFallback(Boolean.FALSE)
                .build();
    }
}
