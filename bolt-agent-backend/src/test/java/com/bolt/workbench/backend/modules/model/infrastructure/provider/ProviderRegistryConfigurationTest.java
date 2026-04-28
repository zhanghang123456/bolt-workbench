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

class ProviderRegistryConfigurationTest {

    @Test
    void shouldSortProvidersUsingBoltDiyRegistrationOrder() {
        ProviderRegistryConfiguration configuration = new ProviderRegistryConfiguration();
        ModelProviderRegistry registry = configuration.modelProviderRegistry(List.of(
                fakeProvider("OpenAI"),
                fakeProvider("LMStudio"),
                fakeProvider("Anthropic"),
                fakeProvider("OpenRouter")));

        assertEquals(List.of("Anthropic", "OpenAI", "OpenRouter", "LMStudio"),
                registry.allProviders().stream().map(ModelProvider::name).toList());
        assertEquals("Anthropic", registry.defaultProvider().name());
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
