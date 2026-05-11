package com.bolt.workbench.backend.modules.model.domain.provider;

import lombok.Builder;
import lombok.Value;

/**
 * 记录 fallback 选择所需的最小策略事实，具体执行留给后续任务实现。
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
