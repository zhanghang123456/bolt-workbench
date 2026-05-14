package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProviderRuntimeConfig {

    private String defaultBaseUrl;
    private String baseUrlEnvKey;
    private String apiTokenEnvKey;
    private boolean supportsCustomBaseUrl;
    private boolean credentialOptional;
    private boolean publicModelDiscovery;
    private ModelDiscoveryMode modelDiscoveryMode;

    /**
     * 兼容旧 publicModelDiscovery 布尔字段，同时提供长期枚举事实源。
     */
    public ModelDiscoveryMode effectiveModelDiscoveryMode() {
        if (modelDiscoveryMode != null) {
            return modelDiscoveryMode;
        }
        if (publicModelDiscovery) {
            return credentialOptional ? ModelDiscoveryMode.LOCAL : ModelDiscoveryMode.PUBLIC;
        }
        return ModelDiscoveryMode.CREDENTIAL_REQUIRED;
    }
}
