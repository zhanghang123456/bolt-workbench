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
 * 汇总 Provider 运行时所需的配置与能力信息。
 */
@Value
@Builder(toBuilder = true)
public class ProviderRuntimeProfile {

    String provider;
    String model;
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
     * 判断当前结果是否经过 legacy 解析路径。
     */
    public boolean usesLegacyResolution() {
        return resolutionTrace != null && resolutionTrace.isLegacyUsed();
    }
}
