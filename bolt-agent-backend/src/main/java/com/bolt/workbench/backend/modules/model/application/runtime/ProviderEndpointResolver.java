package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 统一合并 profile endpoint、credential/baseUrl 覆盖与 provider runtime 默认值。
 */
@Component
public class ProviderEndpointResolver {

    /**
     * endpoint 只包含非敏感运行时事实，baseUrl 优先级按 credential -> profile -> provider default。
     */
    public ProviderEndpoint resolve(
            ModelProvider provider,
            ProviderProfile selectedProfile,
            ProviderCredentialResolutionResult credentialResolutionResult) {
        ProviderEndpoint profileEndpoint = selectedProfile == null ? null : selectedProfile.getEndpoint();
        String baseUrl = credentialResolutionResult != null && hasText(credentialResolutionResult.getBaseUrl())
                ? credentialResolutionResult.getBaseUrl()
                : profileEndpoint != null && hasText(profileEndpoint.getBaseUrl())
                ? profileEndpoint.getBaseUrl()
                : provider == null || provider.runtimeConfig() == null
                ? null
                : provider.runtimeConfig().getDefaultBaseUrl();
        return ProviderEndpoint.builder()
                .baseUrl(baseUrl)
                .defaultHeaders(profileEndpoint == null || profileEndpoint.getDefaultHeaders() == null
                        ? Map.of()
                        : profileEndpoint.getDefaultHeaders())
                .localRuntime(profileEndpoint != null
                        ? profileEndpoint.isLocalRuntime()
                        : provider != null && provider.capabilities() != null && provider.capabilities().isSupportsLocalRuntime())
                .openAiCompatible(profileEndpoint != null
                        ? profileEndpoint.isOpenAiCompatible()
                        : provider != null && provider.capabilities() != null && provider.capabilities().isOpenAiCompatible())
                .build();
    }

    /**
     * 文本判空收敛到 helper，避免 endpoint 选择逻辑反复写重复分支。
     */
    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
