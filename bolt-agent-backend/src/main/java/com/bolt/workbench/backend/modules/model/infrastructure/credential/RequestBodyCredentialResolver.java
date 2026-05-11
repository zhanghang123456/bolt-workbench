package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

@Component
public class RequestBodyCredentialResolver implements CredentialResolver {

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        if (requestBody == null || requestBody.isEmpty()) {
            return Optional.empty();
        }

        String resolvedProvider = ProviderNameAliases.canonicalize(readProvider(requestBody.get("provider"), providerName));
        String apiKey = readString(requestBody, "apiKey");
        String baseUrl = normalize(readString(requestBody, "baseUrl"));

        if (isBlank(apiKey) && requestBody.get("apiKeys") instanceof Map<?, ?> apiKeys && !isBlank(resolvedProvider)) {
            Object value = findMapValue(apiKeys, resolvedProvider);
            apiKey = value == null ? null : Objects.toString(value, null);
        }

        if (isBlank(apiKey) && isBlank(baseUrl) && requestBody.get("enabled") == null) {
            return Optional.empty();
        }

        return Optional.of(ProviderCredentialContext.builder()
                .providerName(resolvedProvider)
                .apiKey(blankToNull(apiKey))
                .baseUrl(baseUrl)
                .enabled(readBoolean(requestBody.get("enabled")))
                .rawSettings(extractRawSettings(requestBody))
                .credentialSource(CredentialSource.REQUEST_BODY)
                .build());
    }

    private Map<String, Object> extractRawSettings(Map<String, Object> requestBody) {
        Map<String, Object> rawSettings = new LinkedHashMap<>();
        copyIfPresent(requestBody, rawSettings, "enabled");
        copyIfPresent(requestBody, rawSettings, "baseUrl");
        copyIfPresent(requestBody, rawSettings, "openAiLikeApiModels");
        copyIfPresent(requestBody, rawSettings, "OPENAI_LIKE_API_MODELS");
        return rawSettings;
    }

    private void copyIfPresent(Map<String, Object> source, Map<String, Object> target, String key) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private Object findMapValue(Map<?, ?> map, String providerName) {
        Object exact = map.get(providerName);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String candidate = Objects.toString(entry.getKey(), null);
            if (providerName.equals(ProviderNameAliases.canonicalize(candidate))) {
                return entry.getValue();
            }
        }
        return null;
    }

    private String readString(Map<String, Object> requestBody, String key) {
        Object value = requestBody.get(key);
        return value == null ? null : Objects.toString(value, null);
    }

    private Boolean readBoolean(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Boolean bool) {
            return bool;
        }
        return Boolean.parseBoolean(String.valueOf(value));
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
