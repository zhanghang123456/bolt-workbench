package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

class DynamicModelCacheTest {

    private DynamicModelCacheKey key;

    @BeforeEach
    void setUp() {
        key = DynamicModelCacheKey.builder()
                .providerName("OpenAI")
                .baseUrlHash("base")
                .credentialHash("credential")
                .build();
    }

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
        assertFalse(key.getCredentialHash().contains("sk-secret"));
        assertFalse(key.getBaseUrlHash().contains("api.openai.com"));
    }

    @Test
    void shouldUseDifferentCredentialHashWhenSettingsChanged() {
        ProviderCredentialContext first = ProviderCredentialContext.builder()
                .providerName("OpenAI")
                .apiKey("sk-secret")
                .baseUrl("https://api.openai.com/v1")
                .rawSettings(Map.of("baseUrl", "https://a.example"))
                .build();
        ProviderCredentialContext second = ProviderCredentialContext.builder()
                .providerName("OpenAI")
                .apiKey("sk-secret")
                .baseUrl("https://api.openai.com/v1")
                .rawSettings(Map.of("baseUrl", "https://b.example"))
                .build();

        assertNotEquals(
                DynamicModelCacheKey.fromContext(first).getCredentialHash(),
                DynamicModelCacheKey.fromContext(second).getCredentialHash());
    }

    @Test
    void shouldGetPutAndEvictByProviderInMemory() {
        InMemoryDynamicModelCache cache = new InMemoryDynamicModelCache();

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

    @Test
    void shouldFallbackToMemoryWhenPrimaryCacheFails() {
        DynamicModelCache delegate = Mockito.mock(DynamicModelCache.class);
        InMemoryDynamicModelCache memory = new InMemoryDynamicModelCache();
        FailSafeDynamicModelCache cache = new FailSafeDynamicModelCache(delegate, memory);
        List<ModelInfo> models = List.of(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384));

        Mockito.doThrow(new IllegalStateException("redis-down"))
                .when(delegate)
                .put(any(), any(), any());

        cache.put(key, models, Duration.ofMinutes(1));

        assertTrue(memory.get(key).isPresent());
    }

    @Test
    void shouldReadFromMemoryWhenRedisMissesInCompositeMode() {
        DynamicModelCache redis = Mockito.mock(DynamicModelCache.class);
        InMemoryDynamicModelCache memory = new InMemoryDynamicModelCache();
        CompositeDynamicModelCache cache = new CompositeDynamicModelCache(redis, memory);
        List<ModelInfo> models = List.of(new ModelInfo("gpt-4.1", "GPT-4.1", "OpenAI", 128000, 16384));

        memory.put(key, models, Duration.ofMinutes(1));
        when(redis.get(any())).thenReturn(java.util.Optional.empty());

        assertEquals(1, cache.get(key).orElseThrow().size());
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
