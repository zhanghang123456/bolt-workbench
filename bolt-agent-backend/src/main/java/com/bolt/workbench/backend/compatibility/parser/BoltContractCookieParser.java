package com.bolt.workbench.backend.compatibility.parser;

import com.bolt.workbench.backend.common.constants.CookieNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderRuntimeConfig;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BoltContractCookieParser {

    private static final TypeReference<Map<String, String>> API_KEYS_TYPE = new TypeReference<>() {
    };
    private static final TypeReference<Map<String, Map<String, Object>>> PROVIDERS_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    public Map<String, String> parseApiKeys(RequestContext requestContext) {
        return parseApiKeys(requestContext.getCookies().get(CookieNames.API_KEYS));
    }

    public Map<String, String> parseApiKeys(String rawCookieValue) {
        if (isBlank(rawCookieValue)) {
            return Collections.emptyMap();
        }
        return readValue(rawCookieValue, API_KEYS_TYPE, Collections.emptyMap());
    }

    public Map<String, ProviderRuntimeConfig> parseProviders(RequestContext requestContext) {
        return parseProviders(requestContext.getCookies().get(CookieNames.PROVIDERS));
    }

    public Map<String, ProviderRuntimeConfig> parseProviders(String rawCookieValue) {
        if (isBlank(rawCookieValue)) {
            return Collections.emptyMap();
        }

        Map<String, Map<String, Object>> rawProviders = readValue(rawCookieValue, PROVIDERS_TYPE, Collections.emptyMap());
        Map<String, ProviderRuntimeConfig> providers = new LinkedHashMap<>();

        rawProviders.forEach((providerName, settings) -> {
            Map<String, Object> extraConfig = new LinkedHashMap<>(settings);
            String baseUrl = asString(extraConfig.remove("baseUrl"));
            providers.put(providerName, new ProviderRuntimeConfig(providerName, baseUrl, null, extraConfig));
        });

        return providers;
    }

    public String parseDefaultProvider(RequestContext requestContext) {
        String defaultProviderCookie = requestContext.getCookies().get(CookieNames.DEFAULT_PROVIDER);
        String selectedProviderCookie = requestContext.getCookies().get("selectedProvider");
        return parseDefaultProvider(defaultProviderCookie, selectedProviderCookie);
    }

    public String parseDefaultProvider(String defaultProviderCookie, String selectedProviderCookie) {
        if (!isBlank(defaultProviderCookie)) {
            return defaultProviderCookie;
        }
        return isBlank(selectedProviderCookie) ? null : selectedProviderCookie;
    }

    private <T> T readValue(String rawValue, TypeReference<T> typeReference, T fallback) {
        try {
            return objectMapper.readValue(rawValue, typeReference);
        } catch (Exception exception) {
            return fallback;
        }
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
