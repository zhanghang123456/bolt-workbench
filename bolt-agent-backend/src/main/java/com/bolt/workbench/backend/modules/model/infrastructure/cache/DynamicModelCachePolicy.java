package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class DynamicModelCachePolicy {

    private static final Duration REMOTE_TTL = Duration.ofMinutes(5);
    private static final Duration LOCAL_TTL = Duration.ofMinutes(1);
    private static final Duration TEMPORARY_CREDENTIAL_TTL = Duration.ofSeconds(30);

    public Duration ttlFor(ModelProvider provider) {
        return provider.capabilities().isSupportsLocalRuntime() ? LOCAL_TTL : REMOTE_TTL;
    }

    public Duration ttlFor(ModelProvider provider, ProviderCredentialContext context) {
        if (context != null && isTemporaryCredential(context.getCredentialSource())) {
            return TEMPORARY_CREDENTIAL_TTL;
        }
        return ttlFor(provider);
    }

    private boolean isTemporaryCredential(CredentialSource source) {
        return source == CredentialSource.REQUEST_BODY
                || source == CredentialSource.REQUEST_HEADER
                || source == CredentialSource.LEGACY_COOKIE
                || source == CredentialSource.REQUEST_OVERRIDE;
    }
}
