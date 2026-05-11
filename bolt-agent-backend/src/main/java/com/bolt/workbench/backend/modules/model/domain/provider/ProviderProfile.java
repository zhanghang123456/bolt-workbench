package com.bolt.workbench.backend.modules.model.domain.provider;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import lombok.Builder;
import lombok.Builder.Default;
import lombok.Singular;
import lombok.Value;

import java.util.Map;

/**
 * 表达可参与解析的 Provider Profile 候选，不耦合持久化或请求来源细节。
 */
@Value
@Builder(toBuilder = true)
public class ProviderProfile {

    ProviderProfileId profileId;
    String profileName;
    String provider;
    String defaultModel;
    ProviderConfigScope scope;
    String scopeTargetId;
    @Default
    boolean enabled = true;
    ProviderEndpoint endpoint;
    ProviderCredentialRef credentialRef;
    ModelCapabilityProfile capability;
    ProviderTimeoutPolicy timeoutPolicy;
    ProviderRetryPolicy retryPolicy;
    ProviderFallbackPolicy fallbackPolicy;
    Boolean dynamicModelDiscoveryAllowed;
    Boolean fallbackAllowed;
    @Default
    boolean legacyProfile = false;
    @Singular("providerOption")
    Map<String, Object> providerOptions;

    /**
     * 标记当前 profile 是否属于 system 作用域，便于查询服务拼装兜底顺序。
     */
    public boolean isSystemScope() {
        return ProviderConfigScope.SYSTEM == scope;
    }
}
