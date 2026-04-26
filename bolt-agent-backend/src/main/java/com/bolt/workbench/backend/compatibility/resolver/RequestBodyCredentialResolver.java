package com.bolt.workbench.backend.compatibility.resolver;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderCredentialContext;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class RequestBodyCredentialResolver implements CredentialResolver {

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String provider,
            RequestContext requestContext,
            Map<String, Object> requestBody) {
        if (requestBody == null || requestBody.isEmpty()) {
            return Optional.empty();
        }

        String providerName = readProvider(requestBody.get("provider"), provider);
        String apiKey = readString(requestBody, "apiKey");
        if (isBlank(apiKey) && requestBody.get("apiKeys") instanceof Map<?, ?> apiKeys) {
            Object resolved = apiKeys.get(providerName);
            apiKey = resolved == null ? null : Objects.toString(resolved, null);
        }
        String baseUrl = readString(requestBody, "baseUrl");

        if (isBlank(apiKey) && isBlank(baseUrl)) {
            return Optional.empty();
        }

        return Optional.of(new ProviderCredentialContext(
                providerName,
                apiKey,
                "requestBody.apiKey",
                baseUrl,
                Map.of(),
                "body"));
    }

    private String readString(Map<String, Object> requestBody, String key) {
        Object value = requestBody.get(key);
        return value == null ? null : Objects.toString(value, null);
    }

    private String readProvider(Object providerValue, String fallbackProvider) {
        if (providerValue instanceof Map<?, ?> providerMap) {
            Object name = providerMap.get("name");
            if (name != null) {
                return Objects.toString(name, null);
            }
        }
        if (providerValue != null) {
            return Objects.toString(providerValue, null);
        }
        return fallbackProvider;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
