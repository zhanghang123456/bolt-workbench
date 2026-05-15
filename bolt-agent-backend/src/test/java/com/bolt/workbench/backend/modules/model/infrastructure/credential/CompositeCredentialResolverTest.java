package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.config.ProviderResolutionConfig;
import com.bolt.workbench.backend.contract.parser.BoltContractCookieParser;
import com.bolt.workbench.backend.modules.model.application.credential.DefaultProviderCredentialResolutionService;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolverProperties;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderProfileCredentialResolver;
import com.bolt.workbench.backend.modules.model.contract.parser.ProviderSettingCookieParser;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CompositeCredentialResolverTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldMergeBodyHeaderCookieEnvAndDefaultByPriority() {
        CompositeCredentialResolver resolver = new CompositeCredentialResolver(serviceWithConfig(
                new MockEnvironment()
                        .withProperty("OPENAI_API_KEY", "sk-env")
                        .withProperty("OPENAI_BASE_URL", "https://env.example.com")));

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
                        "apiKeys", "{\"OpenAI\":\"sk-cookie\"}",
                        "providers", "{\"OpenAI\":{\"enabled\":true,\"baseUrl\":\"https://cookie.example.com\"}}",
                        "selectedProvider", "OpenAI"));

        ProviderCredentialContext context = resolver.resolve(
                "OpenAI",
                requestContext,
                Map.of("provider", "OpenAI", "apiKey", "sk-body"),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://default.example.com")
                        .baseUrlEnvKey("OPENAI_BASE_URL")
                        .apiTokenEnvKey("OPENAI_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .build());

        assertEquals("OpenAI", context.getProviderName());
        assertEquals("sk-env", context.getApiKey());
        assertEquals("https://env.example.com", context.getBaseUrl());
        assertTrue(Boolean.TRUE.equals(context.getEnabled()));
        assertEquals(CredentialSource.SERVER_ENV, context.getCredentialSource());
    }

    @Test
    void shouldFallbackToEnvironmentAndProviderDefault() {
        CompositeCredentialResolver resolver = new CompositeCredentialResolver(serviceWithConfig(
                new MockEnvironment().withProperty("OPENAI_LIKE_API_KEY", "sk-env")));

        ProviderCredentialContext context = resolver.resolve(
                "OpenAILike",
                new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()),
                Map.of(),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://compatible.example.com/v1")
                        .apiTokenEnvKey("OPENAI_LIKE_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .build());

        assertEquals("OpenAILike", context.getProviderName());
        assertEquals("sk-env", context.getApiKey());
        assertEquals("https://compatible.example.com/v1", context.getBaseUrl());
        assertFalse(context.getRawSettings().containsKey("apiKey"));
    }

    /**
     * 统一构造 service 兼容层，验证 Composite 只负责桥接，不再自行编排 resolver。
     */
    private DefaultProviderCredentialResolutionService serviceWithConfig(MockEnvironment environment) {
        ProviderResolutionConfig config = new ProviderResolutionConfig();
        config.setLegacyPriority(ProviderResolutionConfig.LegacyPriority.AFTER_PROFILE);
        return new DefaultProviderCredentialResolutionService(
                config,
                new ProviderCredentialResolverProperties(),
                new ProviderProfileCredentialResolver(),
                new RequestBodyCredentialResolver(),
                new HeaderCredentialResolver(),
                new CookieCredentialResolver(
                        new BoltContractCookieParser(objectMapper),
                        new ProviderSettingCookieParser(objectMapper)),
                new EnvCredentialResolver(environment),
                new ProviderDefaultCredentialResolver(),
                new CredentialRedactor());
    }
}
