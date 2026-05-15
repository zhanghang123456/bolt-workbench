package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.LinkedHashMap;
import java.util.Map;

@Data
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class ProviderCredentialContext {

    private String providerName;
    private String apiKey;
    private String baseUrl;
    private Boolean enabled;
    @Builder.Default
    private Map<String, Object> rawSettings = new LinkedHashMap<>();
    private CredentialSource credentialSource;
    private String providerProfileId;
    private ProviderConfigScope resolvedScope;

    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }

    public boolean hasBaseUrl() {
        return baseUrl != null && !baseUrl.isBlank();
    }
}
