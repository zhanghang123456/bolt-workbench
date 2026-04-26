package com.bolt.workbench.backend.compatibility.resolver;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.compatibility.parser.BoltContractCookieParser;
import com.bolt.workbench.backend.infrastructure.provider.ProviderCredentialContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderRuntimeConfig;
import lombok.RequiredArgsConstructor;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CookieCredentialResolver implements CredentialResolver {

    private final BoltContractCookieParser boltContractCookieParser;

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String provider,
            RequestContext requestContext,
            Map<String, Object> requestBody) {
        Map<String, String> apiKeys = boltContractCookieParser.parseApiKeys(requestContext);
        Map<String, ProviderRuntimeConfig> providers = boltContractCookieParser.parseProviders(requestContext);
        String resolvedProvider = !isBlank(provider) ? provider : boltContractCookieParser.parseDefaultProvider(requestContext);

        if (isBlank(resolvedProvider)) {
            return Optional.empty();
        }

        String apiKey = apiKeys.get(resolvedProvider);
        ProviderRuntimeConfig providerConfig = providers.get(resolvedProvider);
        String baseUrl = providerConfig == null ? null : providerConfig.getBaseUrl();
        Map<String, Object> extraConfig = providerConfig == null || providerConfig.getExtraConfig() == null
                ? Map.of()
                : providerConfig.getExtraConfig();

        if (isBlank(apiKey) && isBlank(baseUrl)) {
            return Optional.empty();
        }

        return Optional.of(new ProviderCredentialContext(
                resolvedProvider,
                apiKey,
                "cookie.apiKeys." + resolvedProvider,
                baseUrl,
                extraConfig,
                "cookie"));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
