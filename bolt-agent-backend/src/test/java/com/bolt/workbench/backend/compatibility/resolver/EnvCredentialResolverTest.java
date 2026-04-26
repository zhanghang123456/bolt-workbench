package com.bolt.workbench.backend.compatibility.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.dto.RequestContext;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EnvCredentialResolverTest {

    @Test
    void shouldResolveCredentialFromEnvironmentMap() {
        EnvCredentialResolver resolver = new EnvCredentialResolver(Map.of(
                "OPENAI_API_KEY", "sk-env",
                "OPENAI_BASE_URL", "https://env.example.com"));
        RequestContext requestContext = new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of());

        var result = resolver.resolve("openai", requestContext, Map.of());

        assertTrue(result.isPresent());
        assertEquals("openai", result.get().getProvider());
        assertEquals("sk-env", result.get().getApiKey());
        assertEquals("https://env.example.com", result.get().getBaseUrl());
    }
}
