package com.bolt.workbench.backend.compatibility.resolver;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderCredentialContext;
import java.util.Map;
import java.util.Optional;

public interface CredentialResolver {

    Optional<ProviderCredentialContext> resolve(
            String provider,
            RequestContext requestContext,
            Map<String, Object> requestBody);
}
