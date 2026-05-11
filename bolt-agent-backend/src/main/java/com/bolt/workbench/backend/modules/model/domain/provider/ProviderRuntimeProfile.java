package com.bolt.workbench.backend.modules.model.domain.provider;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.util.Map;

/**
 * 汇总 Provider 运行时所需的最小完整事实，供后续模型创建与调用链消费。
 */
@Value
@Builder(toBuilder = true)
public class ProviderRuntimeProfile {

    String provider;
    String model;
    ProviderProfileId profileId;
    ProviderConfigScope resolvedScope;
    ProviderEndpoint endpoint;
    ProviderCredentialRef credentialRef;
    @JsonIgnore
    ProviderRuntimeCredential runtimeCredential;
    ModelCapabilityProfile capability;
    ProviderTimeoutPolicy timeoutPolicy;
    ProviderRetryPolicy retryPolicy;
    ProviderFallbackPolicy fallbackPolicy;
    Boolean dynamicModelDiscoveryAllowed;
    Boolean fallbackAllowed;
    ProviderResolutionTrace resolutionTrace;
    @Singular("providerOption")
    Map<String, Object> providerOptions;

    /**
     * 判断当前结果是否走了 legacy 兼容路径，供后续链路做审计或告警。
     */
    public boolean usesLegacyResolution() {
        return resolutionTrace != null && resolutionTrace.isLegacyUsed();
    }
}
