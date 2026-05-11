package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

@Component
public class HeaderCredentialResolver implements CredentialResolver {

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        String authorization = requestContext.getHeaders().get(HeaderNames.AUTHORIZATION);
        String apiKey = extractBearerToken(authorization);
        String resolvedProvider = ProviderNameAliases.canonicalize(
                requestContext.getHeaders().getOrDefault(HeaderNames.X_PROVIDER, providerName));
        String baseUrl = normalize(requestContext.getHeaders().get("X-Provider-Base-Url"));

        if (isBlank(apiKey) && isBlank(baseUrl)) {
            return Optional.empty();
        }

        return Optional.of(ProviderCredentialContext.builder()
                .providerName(resolvedProvider)
                .apiKey(blankToNull(apiKey))
                .baseUrl(baseUrl)
                .credentialSource(CredentialSource.REQUEST_HEADER)
                .build());
    }

    private String extractBearerToken(String authorization) {
        if (authorization == null || authorization.isBlank()) {
            return null;
        }
        if (authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return authorization.substring(7).trim();
        }
        return authorization.trim();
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
