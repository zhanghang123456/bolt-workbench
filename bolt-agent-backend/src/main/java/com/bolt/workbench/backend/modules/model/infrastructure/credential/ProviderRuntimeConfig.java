package com.bolt.workbench.backend.modules.model.infrastructure.credential;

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
}
