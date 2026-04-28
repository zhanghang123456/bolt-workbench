package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Component
@RequiredArgsConstructor
public class CompositeCredentialResolver {

    private static final Logger log = LoggerFactory.getLogger(CompositeCredentialResolver.class);

    private final RequestBodyCredentialResolver requestBodyCredentialResolver;
    private final HeaderCredentialResolver headerCredentialResolver;
    private final CookieCredentialResolver cookieCredentialResolver;
    private final EnvCredentialResolver envCredentialResolver;
    private final ProviderDefaultCredentialResolver providerDefaultCredentialResolver;

    public ProviderCredentialContext resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        List<CredentialResolver> resolvers = List.of(
                requestBodyCredentialResolver,
                headerCredentialResolver,
                cookieCredentialResolver,
                envCredentialResolver,
                providerDefaultCredentialResolver);

        ProviderCredentialContext merged = ProviderCredentialContext.builder()
                .providerName(providerName)
                .rawSettings(new LinkedHashMap<>())
                .build();
        CredentialSource source = null;

        for (CredentialResolver resolver : resolvers) {
            Optional<ProviderCredentialContext> optional = resolver.resolve(providerName, requestContext, requestBody, runtimeConfig);
            if (optional.isEmpty()) {
                continue;
            }

            ProviderCredentialContext candidate = optional.get();
            if (isBlank(merged.getProviderName()) && !isBlank(candidate.getProviderName())) {
                merged.setProviderName(candidate.getProviderName());
            }
            if (isBlank(merged.getApiKey()) && !isBlank(candidate.getApiKey())) {
                merged.setApiKey(candidate.getApiKey());
                source = source == null ? candidate.getCredentialSource() : source;
            }
            if (isBlank(merged.getBaseUrl()) && !isBlank(candidate.getBaseUrl())) {
                merged.setBaseUrl(candidate.getBaseUrl());
                source = source == null ? candidate.getCredentialSource() : source;
            }
            if (merged.getEnabled() == null && candidate.getEnabled() != null) {
                merged.setEnabled(candidate.getEnabled());
                source = source == null ? candidate.getCredentialSource() : source;
            }
            if ((merged.getRawSettings() == null || merged.getRawSettings().isEmpty())
                    && candidate.getRawSettings() != null
                    && !candidate.getRawSettings().isEmpty()) {
                merged.setRawSettings(new LinkedHashMap<>(candidate.getRawSettings()));
            }
        }

        merged.setCredentialSource(source == null ? CredentialSource.PROVIDER_DEFAULT : source);
        if (merged.getRawSettings() == null) {
            merged.setRawSettings(Map.of());
        }

        log.info(
                "Resolved provider credential context provider={} source={} hasApiKey={} hasBaseUrl={}",
                merged.getProviderName(),
                merged.getCredentialSource(),
                merged.hasApiKey(),
                merged.hasBaseUrl());

        return merged;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
