package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class DynamicModelCachePolicy {

    private static final Duration REMOTE_TTL = Duration.ofMinutes(5);
    private static final Duration LOCAL_TTL = Duration.ofMinutes(1);

    public Duration ttlFor(ModelProvider provider) {
        return provider.capabilities().isSupportsLocalRuntime() ? LOCAL_TTL : REMOTE_TTL;
    }
}
