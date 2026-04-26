package com.bolt.workbench.backend.compatibility.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.compatibility.parser.BoltContractCookieParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CompositeCredentialResolverTest {

    @Test
    void shouldRespectBodyHeaderCookieEnvPriority() {
        CompositeCredentialResolver resolver = new CompositeCredentialResolver(
                new RequestBodyCredentialResolver(),
                new HeaderCredentialResolver(),
                new CookieCredentialResolver(new BoltContractCookieParser(new ObjectMapper())),
                new EnvCredentialResolver(Map.of("OPENAI_API_KEY", "sk-env")));

        RequestContext requestContext = new RequestContext(
                "trace-1",
                "request-1",
                null,
                null,
                null,
                Map.of(
                        HeaderNames.AUTHORIZATION, "Bearer sk-header",
                        HeaderNames.X_PROVIDER, "openai"),
                Map.of(
                        "apiKeys", "{\"openai\":\"sk-cookie\"}",
                        "selectedProvider", "openai"));

        var result = resolver.resolve(
                "openai",
                requestContext,
                Map.of(
                        "provider", "openai",
                        "apiKey", "sk-body"));

        assertTrue(result.isPresent());
        assertEquals("sk-body", result.get().getApiKey());
        assertEquals("body", result.get().getSource());
    }
}
