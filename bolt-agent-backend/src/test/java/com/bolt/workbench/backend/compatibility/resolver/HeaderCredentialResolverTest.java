package com.bolt.workbench.backend.compatibility.resolver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import java.util.Map;
import org.junit.jupiter.api.Test;

class HeaderCredentialResolverTest {

    @Test
    void shouldResolveCredentialFromAuthorizationHeader() {
        HeaderCredentialResolver resolver = new HeaderCredentialResolver();
        RequestContext requestContext = new RequestContext(
                "trace-1",
                "request-1",
                null,
                null,
                null,
                Map.of(
                        HeaderNames.AUTHORIZATION, "Bearer sk-header",
                        HeaderNames.X_PROVIDER, "openai"),
                Map.of());

        var result = resolver.resolve(null, requestContext, Map.of());

        assertTrue(result.isPresent());
        assertEquals("openai", result.get().getProvider());
        assertEquals("sk-header", result.get().getApiKey());
    }
}
