package com.bolt.workbench.backend.modules.model.domain.provider;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.time.Duration;
import java.util.Set;

/**
 * 描述 Provider 级重试约束，仅表达策略事实，不提前实现执行逻辑。
 */
@Value
@Builder(toBuilder = true)
public class ProviderRetryPolicy {

    Boolean enabled;
    Integer maxAttempts;
    Duration initialBackoff;
    Duration maxBackoff;
    Boolean exponentialBackoff;
    @Singular("retryableStatusCode")
    Set<Integer> retryableStatusCodes;

    /**
     * 提供显式禁用实例，便于后续 profile 组合时避免空对象语义分歧。
     */
    public static ProviderRetryPolicy disabled() {
        return ProviderRetryPolicy.builder()
                .enabled(Boolean.FALSE)
                .build();
    }
}
