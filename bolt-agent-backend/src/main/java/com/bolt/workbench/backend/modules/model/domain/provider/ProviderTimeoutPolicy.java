package com.bolt.workbench.backend.modules.model.domain.provider;

import lombok.Builder;
import lombok.Value;

import java.time.Duration;

/**
 * 归一化 Provider 调用的超时策略，为后续模型工厂装配提供稳定输入。
 */
@Value
@Builder(toBuilder = true)
public class ProviderTimeoutPolicy {

    Duration connectTimeout;
    Duration readTimeout;
    Duration writeTimeout;
    Duration requestTimeout;

    /**
     * 返回是否至少配置了一项超时，便于后续链路决定是否覆盖默认值。
     */
    public boolean isConfigured() {
        return connectTimeout != null
                || readTimeout != null
                || writeTimeout != null
                || requestTimeout != null;
    }
}
