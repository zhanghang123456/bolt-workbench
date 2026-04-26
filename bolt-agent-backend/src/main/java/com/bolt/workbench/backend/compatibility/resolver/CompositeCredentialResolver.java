package com.bolt.workbench.backend.compatibility.resolver;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.provider.ProviderCredentialContext;
import lombok.RequiredArgsConstructor;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CompositeCredentialResolver {

    private final RequestBodyCredentialResolver requestBodyCredentialResolver;
    private final HeaderCredentialResolver headerCredentialResolver;
    private final CookieCredentialResolver cookieCredentialResolver;
    private final EnvCredentialResolver envCredentialResolver;

    public Optional<ProviderCredentialContext> resolve(
            String provider,
            RequestContext requestContext,
            Map<String, Object> requestBody) {
        List<CredentialResolver> resolvers = List.of(
                requestBodyCredentialResolver,
                headerCredentialResolver,
                cookieCredentialResolver,
                envCredentialResolver);

        return resolvers.stream()
                .map(resolver -> resolver.resolve(provider, requestContext, requestBody))
                .flatMap(Optional::stream)
                .findFirst();
    }
}
