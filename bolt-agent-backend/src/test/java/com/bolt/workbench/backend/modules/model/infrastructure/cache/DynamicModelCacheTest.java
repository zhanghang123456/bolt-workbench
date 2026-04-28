package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DynamicModelCacheTest {

    @Test
    void shouldHashSensitiveFieldsInCacheKey() {
        ProviderCredentialContext context = ProviderCredentialContext.builder()
                .providerName("OpenAI")
                .apiKey("sk-secret")
                .baseUrl("https://api.openai.com/v1")
                .rawSettings(Map.of("enabled", true, "baseUrl", "https://api.openai.com/v1"))
                .build();

        DynamicModelCacheKey key = DynamicModelCacheKey.fromContext(context);

        assertEquals("OpenAI", key.getProviderName());
        assertFalse(key.getApiKeyHash().contains("sk-secret"));
        assertFalse(key.getBaseUrlHash().contains("api.openai.com"));
    }

    @Test
    void shouldGetPutAndEvictByProvider() {
        InMemoryDynamicModelCache cache = new InMemoryDynamicModelCache();
        DynamicModelCacheKey key = DynamicModelCacheKey.builder()
                .providerName("OpenAI")
                .baseUrlHash("base")
                .apiKeyHash("api")
                .settingHash("setting")
                .build();

        cache.put(key, List.of(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384)), Duration.ofMinutes(1));

        assertTrue(cache.get(key).isPresent());
        cache.evictProvider("OpenAI");
        assertTrue(cache.get(key).isEmpty());
    }

    @Test
    void shouldUseDifferentTtlForRemoteAndLocalProviders() {
        DynamicModelCachePolicy policy = new DynamicModelCachePolicy();

        assertEquals(Duration.ofMinutes(5), policy.ttlFor(fakeProvider(false)));
        assertEquals(Duration.ofMinutes(1), policy.ttlFor(fakeProvider(true)));
    }

    private ModelProvider fakeProvider(boolean localRuntime) {
        return new ModelProvider() {
            @Override
            public String name() {
                return localRuntime ? "Ollama" : "OpenAI";
            }

            @Override
            public List<ModelInfo> staticModels() {
                return List.of();
            }

            @Override
            public ProviderInfo providerInfo() {
                return new ProviderInfo(name(), List.of(), null, null, null);
            }

            @Override
            public ProviderRuntimeConfig runtimeConfig() {
                return ProviderRuntimeConfig.builder().build();
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities(true, true, false, true, localRuntime, !localRuntime);
            }
        };
    }
}
