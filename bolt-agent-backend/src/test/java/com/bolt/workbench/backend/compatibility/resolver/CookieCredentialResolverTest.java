package com.bolt.workbench.backend.compatibility.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.compatibility.parser.BoltContractCookieParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CookieCredentialResolverTest {

    @Test
    void shouldResolveCredentialFromLegacyCookies() {
        // Sample source: bolt.diy/app/lib/api/cookies.ts and bolt.diy/app/types/model.ts
        CookieCredentialResolver resolver = new CookieCredentialResolver(new BoltContractCookieParser(new ObjectMapper()));
        RequestContext requestContext = new RequestContext(
                "trace-1",
                "request-1",
                null,
                null,
                null,
                Map.of(),
                Map.of(
                        "apiKeys", "{\"openai\":\"sk-test\"}",
                        "providers", "{\"openai\":{\"enabled\":true,\"baseUrl\":\"https://api.openai.com\"}}",
                        "selectedProvider", "openai"));

        var result = resolver.resolve(null, requestContext, Map.of());

        assertTrue(result.isPresent());
        assertEquals("openai", result.get().getProvider());
        assertEquals("sk-test", result.get().getApiKey());
        assertEquals("https://api.openai.com", result.get().getBaseUrl());
    }
}
