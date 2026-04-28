package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCachePolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.InMemoryDynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.StaticProviderRegistry;
import com.bolt.workbench.backend.modules.model.contract.parser.ProviderSettingCookieParser;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelCatalogApplicationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldFilterDisabledProvidersInAllModels() {
        ModelProvider anthropic = fakeStaticProvider("Anthropic", "claude-3-5-sonnet");
        ModelProvider openAi = fakeStaticProvider("OpenAI", "gpt-4o");
        ProviderApplicationService providerApplicationService = providerApplicationService(
                List.of(anthropic, openAi),
                ProviderCredentialContext.builder().providerName("OpenAI").build());
        ModelCatalogApplicationService service = new ModelCatalogApplicationService(
                providerApplicationService,
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy());

        RequestContext requestContext = new RequestContext(
                "trace-1",
                "request-1",
                null,
                null,
                null,
                Map.of(),
                Map.of("providers", "{\"Anthropic\":{\"enabled\":false},\"OpenAI\":{\"enabled\":true}}"));

        ModelListResult result = service.getAllModels(new ModelCatalogQuery(requestContext, false));

        assertEquals(1, result.getModelList().size());
        assertEquals("gpt-4o", result.getModelList().getFirst().getName());
        assertEquals(2, result.getProviders().size());
        assertEquals("Anthropic", result.getDefaultProvider().getName());
    }

    @Test
    void shouldUseCacheForDynamicProviderLookup() {
        AtomicInteger fetchCount = new AtomicInteger();
        DynamicModelProvider provider = fakeDynamicProvider("OpenAI", fetchCount, false);
        ProviderApplicationService providerApplicationService = providerApplicationService(
                List.of(provider),
                ProviderCredentialContext.builder()
                        .providerName("OpenAI")
                        .apiKey("sk-test")
                        .baseUrl("https://example.com")
                        .rawSettings(Map.of())
                        .build());
        ModelCatalogApplicationService service = new ModelCatalogApplicationService(
                providerApplicationService,
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy());

        ModelCatalogQuery query = new ModelCatalogQuery(
                new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()),
                false);

        service.getModelsByProvider("OpenAI", query);
        service.getModelsByProvider("OpenAI", query);

        assertEquals(1, fetchCount.get());
    }

    @Test
    void shouldFallbackToStaticModelsWhenDynamicFetchFails() {
        DynamicModelProvider provider = fakeDynamicProvider("OpenAI", new AtomicInteger(), true);
        ProviderApplicationService providerApplicationService = providerApplicationService(
                List.of(provider),
                ProviderCredentialContext.builder()
                        .providerName("OpenAI")
                        .apiKey("sk-test")
                        .baseUrl("https://example.com")
                        .rawSettings(Map.of())
                        .build());
        ModelCatalogApplicationService service = new ModelCatalogApplicationService(
                providerApplicationService,
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy());

        ModelListResult result = service.getModelsByProvider(
                "OpenAI",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false));

        assertEquals(1, result.getModelList().size());
        assertEquals("OpenAI-static", result.getModelList().getFirst().getName());
    }

    @Test
    void shouldThrowBizExceptionWhenProviderDoesNotExist() {
        ProviderApplicationService providerApplicationService = providerApplicationService(
                List.of(fakeStaticProvider("Anthropic", "claude")),
                ProviderCredentialContext.builder().providerName("Anthropic").build());
        ModelCatalogApplicationService service = new ModelCatalogApplicationService(
                providerApplicationService,
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy());

        BizException exception = assertThrows(BizException.class, () -> service.getModelsByProvider(
                "Missing",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false)));

        assertEquals(ErrorCodes.INVALID_PROVIDER, exception.getCode());
    }

    private ProviderApplicationService providerApplicationService(List<? extends ModelProvider> providers, ProviderCredentialContext context) {
        CompositeCredentialResolver compositeCredentialResolver = Mockito.mock(CompositeCredentialResolver.class);
        Mockito.when(compositeCredentialResolver.resolve(Mockito.anyString(), Mockito.any(), Mockito.anyMap(), Mockito.any()))
                .thenReturn(context);

        ModelProviderRegistry registry = new StaticProviderRegistry((List<ModelProvider>) providers);
        return new ProviderApplicationService(
                registry,
                compositeCredentialResolver,
                new ProviderSettingCookieParser(objectMapper));
    }

    private ModelProvider fakeStaticProvider(String providerName, String modelName) {
        return new ModelProvider() {
            @Override
            public String name() {
                return providerName;
            }

            @Override
            public List<ModelInfo> staticModels() {
                return List.of(new ModelInfo(modelName, modelName, providerName, 128000, 8192));
            }

            @Override
            public ProviderInfo providerInfo() {
                return new ProviderInfo(providerName, staticModels(), null, null, null);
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

    private DynamicModelProvider fakeDynamicProvider(String providerName, AtomicInteger fetchCount, boolean fail) {
        return new DynamicModelProvider() {
            @Override
            public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
                fetchCount.incrementAndGet();
                if (fail) {
                    throw new IllegalStateException("boom");
                }
                return List.of(new ModelInfo(providerName + "-dynamic", providerName + " Dynamic", providerName, 128000, 8192));
            }

            @Override
            public String name() {
                return providerName;
            }

            @Override
            public List<ModelInfo> staticModels() {
                return List.of(new ModelInfo(providerName + "-static", providerName + " Static", providerName, 128000, 8192));
            }

            @Override
            public ProviderInfo providerInfo() {
                return new ProviderInfo(providerName, staticModels(), null, null, null);
            }

            @Override
            public ProviderRuntimeConfig runtimeConfig() {
                return ProviderRuntimeConfig.builder().defaultBaseUrl("https://example.com").build();
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities(true, true, true, true, false, true);
            }
        };
    }
}
