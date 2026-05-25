package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class ProviderRegistryConfigurationTest {

    @Test
    void shouldSortProvidersUsingBoltDiyRegistrationOrder() {
        ProviderRegistryConfiguration configuration = new ProviderRegistryConfiguration();
        ModelProviderRegistry registry = configuration.modelProviderRegistry(List.of(
                fakeProvider("OpenAI"),
                fakeProvider("LMStudio"),
                fakeProvider("Anthropic"),
                fakeProvider("Deepseek"),
                fakeProvider("OpenRouter")));

        assertEquals(List.of("Anthropic", "Deepseek", "OpenAI", "OpenRouter", "LMStudio"),
                registry.allProviders().stream().map(ModelProvider::name).toList());
        assertEquals("Anthropic", registry.defaultProvider().name());
    }

    /**
     * 验证 legacy provider 别名可映射回契约名称，尤其覆盖大小写与标点敏感名称。
     */
    @Test
    void shouldResolveLegacyProviderAliasesWithoutBreakingCanonicalNames() {
        ProviderRegistryConfiguration configuration = new ProviderRegistryConfiguration();
        ModelProviderRegistry registry = configuration.modelProviderRegistry(List.of(
                fakeProvider("OpenAILike"),
                fakeProvider("LMStudio"),
                fakeProvider("xAI"),
                fakeProvider("Z.ai"),
                fakeProvider("Deepseek")));

        assertSame("OpenAILike", registry.findByName("openai-like").orElseThrow().name());
        assertSame("LMStudio", registry.findByName("lm-studio").orElseThrow().name());
        assertSame("xAI", registry.findByName("xai").orElseThrow().name());
        assertSame("Z.ai", registry.findByName("zai").orElseThrow().name());
        assertSame("Deepseek", registry.findByName("deepseek").orElseThrow().name());
    }

    private ModelProvider fakeProvider(String name) {
        return new ModelProvider() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public List<ModelInfo> staticModels() {
                return List.of();
            }

            @Override
            public ProviderInfo providerInfo() {
                return new ProviderInfo(name, List.of(), null, null, null);
            }

            @Override
            public ProviderRuntimeConfig runtimeConfig() {
                return ProviderRuntimeConfig.builder().build();
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities();
            }
        };
    }
}
