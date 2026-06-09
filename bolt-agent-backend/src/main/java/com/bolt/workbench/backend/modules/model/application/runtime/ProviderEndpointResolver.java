package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 统一合并 credential/baseUrl 覆盖与 provider runtime 默认值，不再消费 profile endpoint。
 */
@Component
public class ProviderEndpointResolver {

    /**
     * endpoint 只包含非敏感运行时事实，baseUrl 优先级按 credential -> provider default。
     */
    public ProviderEndpoint resolve(
            ModelProvider provider,
            ProviderCredentialResolutionResult credentialResolutionResult) {
        String baseUrl = credentialResolutionResult != null && hasText(credentialResolutionResult.getBaseUrl())
                ? credentialResolutionResult.getBaseUrl()
                : provider == null || provider.runtimeConfig() == null
                ? null
                : provider.runtimeConfig().getDefaultBaseUrl();
        return ProviderEndpoint.builder()
                .baseUrl(baseUrl)
                .defaultHeaders(Map.of())
                .localRuntime(provider != null
                        && provider.capabilities() != null
                        && provider.capabilities().isSupportsLocalRuntime())
                .openAiCompatible(provider != null
                        && provider.capabilities() != null
                        && provider.capabilities().isOpenAiCompatible())
                .build();
    }

    /**
     * 文本判空收敛到 helper，避免 endpoint 选择逻辑反复写重复分支。
     */
    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
