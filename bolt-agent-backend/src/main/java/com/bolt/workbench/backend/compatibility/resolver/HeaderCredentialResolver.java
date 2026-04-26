package com.bolt.workbench.backend.compatibility.resolver;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderCredentialContext;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class HeaderCredentialResolver implements CredentialResolver {

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String provider,
            RequestContext requestContext,
            Map<String, Object> requestBody) {
        String authorization = requestContext.getHeaders().get(HeaderNames.AUTHORIZATION);
        String apiKey = extractBearerToken(authorization);
        String providerName = Optional.ofNullable(requestContext.getHeaders().get(HeaderNames.X_PROVIDER)).orElse(provider);

        if (apiKey == null || apiKey.isBlank()) {
            return Optional.empty();
        }

        return Optional.of(new ProviderCredentialContext(
                providerName,
                apiKey,
                HeaderNames.AUTHORIZATION,
                null,
                Map.of(),
                "header"));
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
}
