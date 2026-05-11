package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.contract.parser.BoltContractCookieParser;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.contract.parser.ProviderSettingCookieParser;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
@Slf4j
public class CookieCredentialResolver implements CredentialResolver {

    private final BoltContractCookieParser boltContractCookieParser;
    private final ProviderSettingCookieParser providerSettingCookieParser;

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        Map<String, String> apiKeys = boltContractCookieParser.parseApiKeys(requestContext);
        Map<String, ProviderSettingDto> providerSettings = providerSettingCookieParser.parseCookieSettings(
                requestContext.getCookies());

        String requestedProvider = ProviderNameAliases.canonicalize(providerName);
        String defaultProvider = ProviderNameAliases.canonicalize(boltContractCookieParser.parseDefaultProvider(requestContext));
        String resolvedProvider = requestedProvider != null ? requestedProvider : defaultProvider;

        if (resolvedProvider == null) {
            return Optional.empty();
        }

        String apiKey = lookupInsensitive(apiKeys, resolvedProvider);
        ProviderSettingDto providerSetting = lookupProviderSettings(providerSettings, resolvedProvider);
        String baseUrl = providerSetting == null ? null : normalize(providerSetting.getBaseUrl());
        Boolean enabled = providerSetting == null ? null : providerSetting.getEnabled();

        log.info(
                "Cookie credential lookup provider={}, apiKeysCookiePresent={}, apiKeyMatched={}, providerSettingsPresent={}, baseUrlPresent={}, enabledPresent={}",
                resolvedProvider,
                apiKeys != null && !apiKeys.isEmpty(),
                !isBlank(apiKey),
                providerSetting != null,
                !isBlank(baseUrl),
                enabled != null);

        if (isBlank(apiKey) && isBlank(baseUrl) && enabled == null) {
            return Optional.empty();
        }

        Map<String, Object> rawSettings = new LinkedHashMap<>();
        if (providerSetting != null) {
            if (providerSetting.getEnabled() != null) {
                rawSettings.put("enabled", providerSetting.getEnabled());
            }
            if (providerSetting.getBaseUrl() != null) {
                rawSettings.put("baseUrl", providerSetting.getBaseUrl());
            }
            if (providerSetting.getOpenAiLikeApiModels() != null) {
                rawSettings.put("openAiLikeApiModels", providerSetting.getOpenAiLikeApiModels());
            }
        }

        return Optional.of(ProviderCredentialContext.builder()
                .providerName(resolvedProvider)
                .apiKey(blankToNull(apiKey))
                .baseUrl(baseUrl)
                .enabled(enabled)
                .rawSettings(rawSettings)
                .credentialSource(CredentialSource.LEGACY_COOKIE)
                .build());
    }

    private ProviderSettingDto lookupProviderSettings(Map<String, ProviderSettingDto> providerSettings, String providerName) {
        ProviderSettingDto exact = providerSettings.get(providerName);
        if (exact != null) {
            return exact;
        }
        return providerSettings.entrySet().stream()
                .filter(entry -> providerName.equals(ProviderNameAliases.canonicalize(entry.getKey())))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
    }

    private String lookupInsensitive(Map<String, String> values, String providerName) {
        String exact = values.get(providerName);
        if (exact != null) {
            return exact;
        }
        return values.entrySet().stream()
                .filter(entry -> providerName.equals(ProviderNameAliases.canonicalize(entry.getKey())))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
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
