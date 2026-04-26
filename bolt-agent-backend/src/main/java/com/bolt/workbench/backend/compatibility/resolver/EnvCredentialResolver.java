package com.bolt.workbench.backend.compatibility.resolver;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderCredentialContext;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class EnvCredentialResolver implements CredentialResolver {

    private final Map<String, String> environment;

    public EnvCredentialResolver() {
        this(System.getenv());
    }

    EnvCredentialResolver(Map<String, String> environment) {
        this.environment = environment == null ? Collections.emptyMap() : environment;
    }

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String provider,
            RequestContext requestContext,
            Map<String, Object> requestBody) {
        if (provider == null || provider.isBlank()) {
            return Optional.empty();
        }

        String envPrefix = provider.toUpperCase(Locale.ROOT).replace('-', '_');
        String apiKey = environment.get(envPrefix + "_API_KEY");
        String baseUrl = environment.get(envPrefix + "_BASE_URL");

        if (isBlank(apiKey) && isBlank(baseUrl)) {
            return Optional.empty();
        }

        return Optional.of(new ProviderCredentialContext(
                provider,
                apiKey,
                envPrefix + "_API_KEY",
                baseUrl,
                Map.of(),
                "env"));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
