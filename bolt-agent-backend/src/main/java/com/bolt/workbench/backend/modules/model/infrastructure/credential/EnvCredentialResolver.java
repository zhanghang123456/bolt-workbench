package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

@Component
public class EnvCredentialResolver implements CredentialResolver {

    private final Environment environment;

    @Autowired
    public EnvCredentialResolver(Environment environment) {
        this.environment = environment;
    }

    EnvCredentialResolver() {
        this.environment = null;
    }

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        String resolvedProvider = ProviderNameAliases.canonicalize(providerName);
        if (resolvedProvider == null || runtimeConfig == null) {
            return Optional.empty();
        }

        String apiKey = lookup(runtimeConfig.getApiTokenEnvKey());
        String baseUrl = normalize(lookup(runtimeConfig.getBaseUrlEnvKey()));

        if (isBlank(apiKey) && isBlank(baseUrl)) {
            return Optional.empty();
        }

        return Optional.of(ProviderCredentialContext.builder()
                .providerName(resolvedProvider)
                .apiKey(blankToNull(apiKey))
                .baseUrl(baseUrl)
                .credentialSource(CredentialSource.SERVER_ENV)
                .build());
    }

    private String lookup(String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String systemValue = System.getenv(key);
        if (systemValue != null && !systemValue.isBlank()) {
            return systemValue;
        }
        return environment == null ? null : environment.getProperty(key);
    }

    private String blankToNull(String value) {
        return isBlank(value) ? null : value;
    }

    private String normalize(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && normalized.endsWith("/")) {
            return normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
