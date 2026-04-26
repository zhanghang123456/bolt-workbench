package com.bolt.workbench.backend.compatibility.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.dto.RequestContext;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RequestBodyCredentialResolverTest {

    @Test
    void shouldResolveCredentialFromRequestBody() {
        RequestBodyCredentialResolver resolver = new RequestBodyCredentialResolver();
        RequestContext requestContext = new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of());

        var result = resolver.resolve(
                "openai",
                requestContext,
                Map.of(
                        "provider", "openai",
                        "apiKey", "sk-body",
                        "baseUrl", "https://body.example.com"));

        assertTrue(result.isPresent());
        assertEquals("openai", result.get().getProvider());
        assertEquals("sk-body", result.get().getApiKey());
        assertEquals("https://body.example.com", result.get().getBaseUrl());
    }

    @Test
    void shouldResolveProviderObjectAndApiKeysMapFromLegacyBody() {
        // Sample source: bolt.diy/app/lib/hooks/usePromptEnhancer.ts and bolt.diy/app/routes/api.llmcall.ts
        RequestBodyCredentialResolver resolver = new RequestBodyCredentialResolver();
        RequestContext requestContext = new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of());

        var result = resolver.resolve(
                null,
                requestContext,
                Map.of(
                        "provider", Map.of("name", "openai"),
                        "apiKeys", Map.of("openai", "sk-map")));

        assertTrue(result.isPresent());
        assertEquals("openai", result.get().getProvider());
        assertEquals("sk-map", result.get().getApiKey());
    }
}
