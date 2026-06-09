package com.bolt.workbench.backend.modules.model.application.credential;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolverProperties.ProviderCredentialConfig;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ConfigCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderDefaultCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import org.junit.jupiter.api.Test;

class ConfigCredentialResolverTest {

    /**
     * OpenAI 凭证应优先来自后端 YAML 绑定配置，并在 trace 中保留 config-only 命中事实。
     */
    @Test
    void shouldResolveOpenAiCredentialFromBackendConfig() {
        ProviderCredentialResolverProperties properties = new ProviderCredentialResolverProperties();
        properties.getProviders().put("OpenAI", providerConfig("sk-openai-secret", "https://api.openai.com/v1/"));

        DefaultProviderCredentialResolutionService service = new DefaultProviderCredentialResolutionService(
                properties,
                new ConfigCredentialResolver(properties),
                new ProviderDefaultCredentialResolver(),
                new CredentialRedactor());

        var result = service.resolve(ProviderCredentialResolutionCommand.builder()
                .provider("openai")
                .runtimeConfig(ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://fallback.invalid")
                        .build())
                .build());

        assertEquals("OpenAI", result.getProvider());
        assertEquals("https://api.openai.com/v1", result.getBaseUrl());
        assertEquals(CredentialSource.SERVER_CONFIG, result.getCredentialSource());
        assertEquals("config:OpenAI", result.getCredentialRef().getReferenceId());
        assertEquals("sk-...et", result.getRuntimeCredential().getSecretHint());
        assertEquals("sk-openai-secret", result.getRuntimeCredential().getApiKey());
        assertFalse(result.isCredentialOptional());
        assertTrue(result.isResolved());
        assertEquals("server-config", result.getResolutionTrace().getSteps().getFirst().getSource());
        assertEquals("config:OpenAI", result.getResolutionTrace().getSteps().getFirst().getCredentialRefId());
    }

    /**
     * Deepseek 这类别名 provider 也应能命中后端配置，并把 baseUrl 做统一归一化。
     */
    @Test
    void shouldResolveDeepseekCredentialFromBackendConfigAlias() {
        ProviderCredentialResolverProperties properties = new ProviderCredentialResolverProperties();
        properties.getProviders().put("Deepseek", providerConfig("sk-deepseek-secret", "https://api.deepseek.com/"));

        ConfigCredentialResolver resolver = new ConfigCredentialResolver(properties);
        var context = resolver.resolve(
                "deepseek",
                null,
                java.util.Map.of(),
                ProviderRuntimeConfig.builder().build());

        assertTrue(context.isPresent());
        assertEquals("Deepseek", context.get().getProviderName());
        assertEquals("https://api.deepseek.com", context.get().getBaseUrl());
        assertEquals("sk-deepseek-secret", context.get().getApiKey());
        assertEquals(CredentialSource.SERVER_CONFIG, context.get().getCredentialSource());
    }

    /**
     * application-test.yml 中的 provider 占位结构必须能绑定到后端配置对象，避免 YAML 写了却不生效。
     */
    @Test
    void shouldBindProviderCredentialPropertiesFromApplicationTestYaml() throws Exception {
        var environment = new org.springframework.core.env.StandardEnvironment();
        environment.getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource(
                "testOverrides",
                java.util.Map.of(
                        "BOLT_TEST_OPENAI_API_KEY", "sk-openai-yaml",
                        "BOLT_TEST_DEEPSEEK_API_KEY", "sk-deepseek-yaml")));

        var loader = new org.springframework.boot.env.YamlPropertySourceLoader();
        var resource = new org.springframework.core.io.ClassPathResource("application-test.yml");
        for (org.springframework.core.env.PropertySource<?> propertySource : loader.load("application-test", resource)) {
            environment.getPropertySources().addLast(propertySource);
        }
        org.springframework.boot.context.properties.source.ConfigurationPropertySources.attach(environment);

        ProviderCredentialResolverProperties properties = org.springframework.boot.context.properties.bind.Binder.get(environment)
                .bind(
                        "bolt.provider.credential",
                        org.springframework.boot.context.properties.bind.Bindable.of(ProviderCredentialResolverProperties.class))
                .orElseThrow(() -> new IllegalStateException("provider credential properties should bind from yaml"));

        ProviderCredentialConfig openAi = properties.resolveProvider("OpenAI");
        ProviderCredentialConfig deepseek = properties.resolveProvider("Deepseek");

        assertTrue(properties.isConfigEnabled());
        assertTrue(properties.isDefaultEnabled());
        assertNotNull(openAi);
        assertNotNull(deepseek);
        assertEquals("sk-openai-yaml", environment.resolvePlaceholders(openAi.getApiKey()));
        assertEquals("https://api.openai.com/v1", environment.resolvePlaceholders(openAi.getBaseUrl()));
        assertEquals("sk-deepseek-yaml", environment.resolvePlaceholders(deepseek.getApiKey()));
        assertEquals("https://api.deepseek.com", environment.resolvePlaceholders(deepseek.getBaseUrl()));
    }

    private ProviderCredentialConfig providerConfig(String apiKey, String baseUrl) {
        ProviderCredentialConfig config = new ProviderCredentialConfig();
        config.setEnabled(Boolean.TRUE);
        config.setApiKey(apiKey);
        config.setBaseUrl(baseUrl);
        return config;
    }
}
