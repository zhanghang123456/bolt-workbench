package com.bolt.workbench.backend.infrastructure.provider;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class ProviderCredentialContext {

    private String provider;
    private String apiKey;
    private String apiKeyRef;
    private String baseUrl;
    private Map<String, Object> extraConfig;
    private String source;
}
