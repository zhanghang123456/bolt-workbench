package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.ProviderCapabilityConfig;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.application.capability.DefaultModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationService;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionService;
import com.bolt.workbench.backend.modules.model.application.discovery.DynamicModelDiscoveryApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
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
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelCatalogApplicationServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * 验证 `/api/models` 仍遵循 provider setting 开关，避免隐藏 provider 被重新列入目录。
     */
    @Test
    void shouldFilterDisabledProvidersInAllModels() {
        ModelProvider anthropic = fakeStaticProvider("Anthropic", "claude-3-5-sonnet");
        ModelProvider openAi = fakeStaticProvider("OpenAI", "gpt-4o");
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("Anthropic", "claude-3-5-sonnet", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE),
                profile("OpenAI", "gpt-4o", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationService(List.of(anthropic, openAi), ProviderCredentialContext.builder().providerName("OpenAI").build()),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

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

    /**
     * 验证全量目录会合并动态与静态模型，并继续复用动态缓存避免重复拉取。
     */
    @Test
    void shouldMergeDynamicModelsIntoAllModelsAndReuseCache() {
        AtomicInteger fetchCount = new AtomicInteger();
        DynamicModelProvider provider = fakeDynamicProvider("OpenAI", fetchCount, false);
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenAI", "OpenAI-static", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE),
                profile("OpenAI", "OpenAI-dynamic", CapabilitySupport.UNKNOWN, ModelLifecycleStatus.UNKNOWN));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationService(List.of(provider), ProviderCredentialContext.builder()
                        .providerName("OpenAI")
                        .apiKey("sk-test")
                        .baseUrl("https://example.com")
                        .rawSettings(Map.of())
                        .build()),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelCatalogQuery query = new ModelCatalogQuery(
                new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()),
                false);

        ModelListResult firstResult = service.getAllModels(query);
        ModelListResult secondResult = service.getAllModels(query);

        assertEquals(2, firstResult.getModelList().size());
        assertEquals(1, fetchCount.get());
        assertEquals(2, secondResult.getModelList().size());
        assertTrue(firstResult.findDiscoveryResult("OpenAI").isAttempted());
        assertTrue(firstResult.findDiscoveryResult("OpenAI").isSucceeded());
        assertEquals(ModelDiscoveryMode.CREDENTIAL_REQUIRED, firstResult.findDiscoveryResult("OpenAI").getMode());
    }

    /**
     * OpenRouter 目录接口缺 credential 时，仍应走公开动态发现而不是退化为仅静态模型。
     */
    @Test
    void shouldSkipDynamicDiscoveryForAllModelsWhenCredentialIsMissing() {
        DynamicModelProvider provider = fakeDynamicProvider("OpenRouter", new AtomicInteger(), false);
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenRouter", "OpenRouter-static", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationServiceThrowingCredentialError(List.of(provider)),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelListResult result = assertDoesNotThrow(() -> service.getAllModels(
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false)));

        assertEquals(2, result.getModelList().size());
        assertTrue(result.getModelList().stream().anyMatch(modelInfo -> "OpenRouter-dynamic".equals(modelInfo.getName())));
    }

    /**
     * 验证未知能力不会阻断旧目录返回，动态模型仍按旧逻辑展示给前端。
     */
    @Test
    void shouldKeepUnknownModelVisibleWhenCapabilityIsUnknown() {
        DynamicModelProvider provider = fakeDynamicProvider("OpenAI", new AtomicInteger(), false);
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenAI", "OpenAI-static", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE),
                ModelCapabilityProfile.unknown("OpenAI", "OpenAI-dynamic"));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationService(List.of(provider), ProviderCredentialContext.builder()
                        .providerName("OpenAI")
                        .apiKey("sk-test")
                        .baseUrl("https://example.com")
                        .rawSettings(Map.of())
                        .build()),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelListResult result = service.getModelsByProvider(
                "OpenAI",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false));

        ModelInfo dynamicModel = result.getModelList().stream()
                .filter(modelInfo -> "OpenAI-dynamic".equals(modelInfo.getName()))
                .findFirst()
                .orElseThrow();
        assertEquals(CapabilitySupport.UNKNOWN, result.findCapabilityProfile(dynamicModel).getStreaming());
    }

    /**
     * 单 provider 刷新缺 credential 时，OpenRouter 仍应走公开动态发现并返回完整列表。
     */
    @Test
    void shouldSkipDynamicDiscoveryForProviderRouteWhenCredentialIsMissing() {
        DynamicModelProvider provider = fakeDynamicProvider("OpenRouter", new AtomicInteger(), false);
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenRouter", "OpenRouter-static", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationServiceThrowingCredentialError(List.of(provider)),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelListResult result = assertDoesNotThrow(() -> service.getModelsByProvider(
                "OpenRouter",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false)));

        assertEquals(2, result.getModelList().size());
        assertTrue(result.getModelList().stream().anyMatch(modelInfo -> "OpenRouter-dynamic".equals(modelInfo.getName())));
    }

    /**
     * OpenRouter 的模型目录接口本身是公开的，缺 key 时仍应继续执行动态发现。
     */
    @Test
    void shouldUsePublicDynamicDiscoveryForOpenRouterWithoutCredential() {
        AtomicInteger fetchCount = new AtomicInteger();
        DynamicModelProvider provider = fakeDynamicProvider("OpenRouter", fetchCount, false);
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenRouter", "OpenRouter-static", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE),
                profile("OpenRouter", "OpenRouter-dynamic", CapabilitySupport.UNKNOWN, ModelLifecycleStatus.UNKNOWN));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationServiceThrowingCredentialError(List.of(provider)),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelListResult result = assertDoesNotThrow(() -> service.getModelsByProvider(
                "OpenRouter",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false)));

        assertEquals(2, result.getModelList().size());
        assertEquals(1, fetchCount.get());
        assertTrue(result.findDiscoveryResult("OpenRouter").isAttempted());
        assertTrue(result.findDiscoveryResult("OpenRouter").isSucceeded());
        assertEquals(ModelDiscoveryMode.PUBLIC, result.findDiscoveryResult("OpenRouter").getMode());
    }

    /**
     * 验证 capability-only 的 disabled 模型也会出现在目录中，便于前端感知禁用状态。
     */
    @Test
    void shouldExposeDisabledCapabilityOnlyModelInCatalog() {
        ModelProvider provider = fakeStaticProvider("OpenAI", "gpt-4o");
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenAI", "gpt-4o", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE),
                profile("OpenAI", "gpt-disabled", CapabilitySupport.UNSUPPORTED, ModelLifecycleStatus.DISABLED));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationService(List.of(provider), ProviderCredentialContext.builder().providerName("OpenAI").build()),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelListResult result = service.getModelsByProvider(
                "OpenAI",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false));

        ModelInfo disabledModel = result.getModelList().stream()
                .filter(modelInfo -> "gpt-disabled".equals(modelInfo.getName()))
                .findFirst()
                .orElseThrow();
        assertEquals(ModelLifecycleStatus.DISABLED, result.findCapabilityProfile(disabledModel).getLifecycleStatus());
    }

    /**
     * 验证 strict 模式在当前目录范围没有满足要求的模型时，会抛出统一业务错误。
     */
    @Test
    void shouldThrowCapabilityViolationWhenStrictModeRejectsCatalogScope() {
        ModelProvider provider = fakeStaticProvider("OpenAI", "gpt-4o");
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("OpenAI", "gpt-4o", CapabilitySupport.UNSUPPORTED, ModelLifecycleStatus.AVAILABLE));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationService(List.of(provider), ProviderCredentialContext.builder().providerName("OpenAI").build()),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelCatalogQuery query = new ModelCatalogQuery(
                new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()),
                false,
                "strict",
                ModelCapabilityRequirement.builder().requiresToolCalling(true).build());

        BizException exception = assertThrows(BizException.class, () -> service.getModelsByProvider("OpenAI", query));

        assertEquals("MODEL_CAPABILITY_VIOLATION", exception.getCode());
        assertTrue(String.valueOf(exception.getDetails().get("violationsByModel")).contains("model.capability.unsupported"));
    }

    /**
     * 目录 provider 路由对未实现 provider 返回空列表，避免前端切换 provider 时直接 400。
     */
    @Test
    void shouldReturnEmptyCatalogWhenProviderDoesNotExist() {
        DefaultModelCapabilityApplicationService capabilityService = capabilityServiceForProfiles(
                profile("Anthropic", "claude", CapabilitySupport.SUPPORTED, ModelLifecycleStatus.AVAILABLE));
        ModelCatalogApplicationService service = modelCatalogService(
                providerApplicationService(List.of(fakeStaticProvider("Anthropic", "claude")),
                        ProviderCredentialContext.builder().providerName("Anthropic").build()),
                new InMemoryDynamicModelCache(),
                new DynamicModelCachePolicy(),
                capabilityService,
                validationService());

        ModelListResult result = service.getModelsByProvider(
                "Missing",
                new ModelCatalogQuery(new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()), false));

        assertTrue(result.getModelList().isEmpty());
    }

    /**
     * 测试侧通过 discovery 接口封装动态发现与缓存，保持目录服务不再直连 credential/cache 细节。
     */
    private ModelCatalogApplicationService modelCatalogService(
            ProviderApplicationService providerApplicationService,
            InMemoryDynamicModelCache dynamicModelCache,
            DynamicModelCachePolicy dynamicModelCachePolicy,
            DefaultModelCapabilityApplicationService capabilityService,
            ModelCapabilityValidationService validationService) {
        DynamicModelDiscoveryApplicationService discoveryApplicationService = (provider, query) -> {
            ModelDiscoveryMode discoveryMode = provider.runtimeConfig().effectiveModelDiscoveryMode();
            if (!(provider instanceof DynamicModelProvider dynamicModelProvider)) {
                return ModelDiscoveryResult.notAttempted(provider.name(), ModelDiscoveryMode.STATIC_ONLY, "DYNAMIC_DISCOVERY_UNSUPPORTED");
            }
            ProviderCredentialContext context;
            try {
                context = providerApplicationService.resolveCredentialContext(provider.name(), query.getRequestContext(), Map.of());
            } catch (BizException exception) {
                if (discoveryMode == ModelDiscoveryMode.PUBLIC || discoveryMode == ModelDiscoveryMode.LOCAL) {
                    context = ProviderCredentialContext.builder()
                            .providerName(provider.name())
                            .baseUrl(provider.runtimeConfig().getDefaultBaseUrl())
                            .build();
                } else {
                    return ModelDiscoveryResult.notAttempted(provider.name(), discoveryMode, exception.getCode());
                }
            }
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            List<ModelInfo> cached = dynamicModelCache.get(cacheKey).orElse(null);
            if (cached != null) {
                return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), cached);
            }
            List<ModelInfo> models = dynamicModelProvider.fetchDynamicModels(context, false);
            dynamicModelCache.put(cacheKey, models, dynamicModelCachePolicy.ttlFor(provider, context));
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), models);
        };
        return new ModelCatalogApplicationService(
                providerApplicationService,
                discoveryApplicationService,
                capabilityService,
                validationService);
    }

    /**
     * 复用真实 provider registry 与 cookie parser，保证测试聚焦目录应用层行为。
     */
    private ProviderApplicationService providerApplicationService(List<? extends ModelProvider> providers, ProviderCredentialContext context) {
        ProviderCredentialResolutionService credentialResolutionService = Mockito.mock(ProviderCredentialResolutionService.class);
        Mockito.when(credentialResolutionService.resolve(Mockito.any()))
                .thenAnswer(invocation -> {
                    String provider = invocation.<com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionCommand>getArgument(0).getProvider();
                    return ProviderCredentialResolutionResult.builder()
                            .provider(provider)
                            .baseUrl(context.getBaseUrl())
                            .enabled(context.getEnabled())
                            .runtimeCredential(com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential.builder()
                                    .provider(provider)
                                    .source(context.getCredentialSource())
                                    .apiKey(context.getApiKey())
                                    .build())
                            .credentialSource(context.getCredentialSource())
                            .rawSettings(context.getRawSettings() == null ? Map.of() : context.getRawSettings())
                            .build();
                });

        ModelProviderRegistry registry = new StaticProviderRegistry((List<ModelProvider>) providers);
        return new ProviderApplicationService(
                registry,
                credentialResolutionService,
                new ProviderSettingCookieParser(objectMapper));
    }

    /**
     * 构造缺 credential 的 provider 应用服务，模拟目录接口未配置 key 的真实联调场景。
     */
    private ProviderApplicationService providerApplicationServiceThrowingCredentialError(List<? extends ModelProvider> providers) {
        ProviderCredentialResolutionService credentialResolutionService = Mockito.mock(ProviderCredentialResolutionService.class);
        Mockito.when(credentialResolutionService.resolve(Mockito.any()))
                .thenThrow(new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Invalid or missing API key"));

        ModelProviderRegistry registry = new StaticProviderRegistry((List<ModelProvider>) providers);
        return new ProviderApplicationService(
                registry,
                credentialResolutionService,
                new ProviderSettingCookieParser(objectMapper));
    }

    /**
     * 用最小 mock capability service 固定 provider 维度能力列表，避免重复依赖 resolver 细节。
     */
    private DefaultModelCapabilityApplicationService capabilityServiceForProfiles(ModelCapabilityProfile... profiles) {
        DefaultModelCapabilityApplicationService capabilityService = Mockito.mock(DefaultModelCapabilityApplicationService.class);
        Map<String, List<ModelCapabilityProfile>> profilesByProvider = new java.util.LinkedHashMap<>();
        Map<String, ModelCapabilityProfile> profilesByKey = new java.util.LinkedHashMap<>();
        for (ModelCapabilityProfile profile : profiles) {
            profilesByProvider.computeIfAbsent(profile.getProvider(), ignored -> new java.util.ArrayList<>()).add(profile);
            profilesByKey.put(profile.getProvider() + ":" + profile.getModel(), profile);
        }
        Mockito.when(capabilityService.listCapabilities(Mockito.anyString()))
                .thenAnswer(invocation -> profilesByProvider.getOrDefault(invocation.getArgument(0), List.of()));
        Mockito.when(capabilityService.getCapability(Mockito.anyString(), Mockito.anyString()))
                .thenAnswer(invocation -> profilesByKey.getOrDefault(
                        invocation.getArgument(0) + ":" + invocation.getArgument(1),
                        ModelCapabilityProfile.unknown(invocation.getArgument(0), invocation.getArgument(1))));
        return capabilityService;
    }

    /**
     * 统一使用真实 validation service，确保 warn/strict 语义与生产代码一致。
     */
    private ModelCapabilityValidationService validationService() {
        ProviderCapabilityConfig providerCapabilityConfig = new ProviderCapabilityConfig();
        providerCapabilityConfig.setValidationMode(com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationMode.WARN);
        return new ModelCapabilityValidationService(providerCapabilityConfig, new ModelCapabilityApplicationService());
    }

    /**
     * 构造最小能力画像，便于测试目录接入而非能力 resolver 本身。
     */
    private ModelCapabilityProfile profile(
            String provider,
            String model,
            CapabilitySupport toolCalling,
            ModelLifecycleStatus lifecycleStatus) {
        return ModelCapabilityProfile.builder()
                .provider(provider)
                .model(model)
                .streaming(CapabilitySupport.SUPPORTED)
                .toolCalling(toolCalling)
                .structuredOutput(CapabilitySupport.SUPPORTED)
                .vision(CapabilitySupport.UNKNOWN)
                .imageInput(CapabilitySupport.UNKNOWN)
                .contextWindow(128_000)
                .maxOutputTokens(16_384)
                .capabilitySource(ModelCapabilitySource.PROVIDER_METADATA)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .lifecycleStatus(lifecycleStatus)
                .build();
    }

    /**
     * 构造静态 provider，满足目录链路需要的最小 provider 元数据。
     */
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

    /**
     * 构造动态 provider，用于验证动态发现合并与缓存回退行为。
     */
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
                return ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://example.com")
                        .publicModelDiscovery("OpenRouter".equals(providerName))
                        .build();
            }

            @Override
            public ProviderCapabilities capabilities() {
                return new ProviderCapabilities(true, true, true, true, false, true);
            }
        };
    }
}
