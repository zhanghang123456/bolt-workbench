package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

@Component
public class ProviderDefaultCredentialResolver implements CredentialResolver {

    @Override
    public Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        String resolvedProvider = ProviderNameAliases.canonicalize(providerName);
        if (resolvedProvider == null) {
            return Optional.empty();
        }

        return Optional.of(ProviderCredentialContext.builder()
                .providerName(resolvedProvider)
                .baseUrl(normalize(runtimeConfig == null ? null : runtimeConfig.getDefaultBaseUrl()))
                .credentialSource(CredentialSource.PROVIDER_DEFAULT)
                .build());
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.endsWith("/")) {
            return value.substring(0, value.length() - 1);
        }
        return value;
    }
}
