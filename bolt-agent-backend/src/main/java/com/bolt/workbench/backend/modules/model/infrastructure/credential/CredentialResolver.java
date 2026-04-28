package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;

import java.util.Map;
import java.util.Optional;

public interface CredentialResolver {

    Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig);
}
