package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CompositeModelCapabilityResolverTest {

    /**
     * 验证 DB override 的 disabled 生命周期会压过静态与启发式来源。
     */
    @Test
    void shouldPreferDisabledOverrideLifecycle() {
        CompositeModelCapabilityResolver resolver = new CompositeModelCapabilityResolver(
                databaseOverrideResolver(profile("OpenAI", "gpt-4.1").toBuilder()
                        .lifecycleStatus(ModelLifecycleStatus.DISABLED)
                        .capabilitySource(ModelCapabilitySource.MANUAL_OVERRIDE)
                        .capabilityConfidence(CapabilityConfidence.VERIFIED)
                        .build()),
                staticResolver(profile("OpenAI", "gpt-4.1").toBuilder()
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .capabilityConfidence(CapabilityConfidence.DECLARED)
                        .build()),
                dynamicResolver(),
                heuristicResolver(profile("OpenAI", "gpt-4.1").toBuilder()
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilitySource(ModelCapabilitySource.PROVIDER_METADATA)
                        .capabilityConfidence(CapabilityConfidence.INFERRED)
                        .build()),
                new UnknownModelCapabilityResolver());

        ModelCapabilityProfile profile = resolver.resolve("OpenAI", "gpt-4.1").orElseThrow();

        assertEquals(ModelLifecycleStatus.DISABLED, profile.getLifecycleStatus());
        assertEquals(ModelCapabilitySource.MANUAL_OVERRIDE, profile.getCapabilitySource());
    }

    /**
     * 验证 partial override 仅覆盖显式字段，不会清空静态来源的既有能力事实。
     */
    @Test
    void shouldKeepLowerPriorityFieldsWhenOverrideIsPartial() {
        CompositeModelCapabilityResolver resolver = new CompositeModelCapabilityResolver(
                databaseOverrideResolver(ModelCapabilityProfile.builder()
                        .provider("OpenAI")
                        .model("gpt-4.1")
                        .toolCalling(CapabilitySupport.UNSUPPORTED)
                        .capabilitySource(ModelCapabilitySource.MANUAL_OVERRIDE)
                        .capabilityConfidence(CapabilityConfidence.VERIFIED)
                        .build()),
                staticResolver(profile("OpenAI", "gpt-4.1").toBuilder()
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.SUPPORTED)
                        .contextWindow(128000)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .capabilityConfidence(CapabilityConfidence.DECLARED)
                        .build()),
                dynamicResolver(),
                heuristicResolver(),
                new UnknownModelCapabilityResolver());

        ModelCapabilityProfile profile = resolver.resolve("OpenAI", "gpt-4.1").orElseThrow();

        assertEquals(CapabilitySupport.SUPPORTED, profile.getStreaming());
        assertEquals(CapabilitySupport.UNSUPPORTED, profile.getToolCalling());
        assertEquals(128000, profile.getContextWindow());
        assertEquals(ModelCapabilitySource.MANUAL_OVERRIDE, profile.getCapabilitySource());
    }

    /**
     * 验证所有来源都缺失时仍返回 UNKNOWN，而不是向上层暴露 null。
     */
    @Test
    void shouldFallbackToUnknownProfileWhenNoSourceMatches() {
        CompositeModelCapabilityResolver resolver = new CompositeModelCapabilityResolver(
                databaseOverrideResolver(),
                staticResolver(),
                dynamicResolver(),
                heuristicResolver(),
                new UnknownModelCapabilityResolver());

        ModelCapabilityProfile profile = resolver.resolve("OpenAI", "missing-model").orElseThrow();

        assertEquals(CapabilitySupport.UNKNOWN, profile.getStreaming());
        assertEquals(ModelLifecycleStatus.UNKNOWN, profile.getLifecycleStatus());
        assertEquals(ModelCapabilitySource.UNKNOWN, profile.getCapabilitySource());
    }

    /**
     * 验证动态发现能力优先于静态内置能力，符合 C-DISC-05 的解析顺序。
     */
    @Test
    void shouldPreferDynamicDiscoveryOverStaticBuiltin() {
        CompositeModelCapabilityResolver resolver = new CompositeModelCapabilityResolver(
                databaseOverrideResolver(),
                staticResolver(profile("OpenAI", "gpt-dynamic").toBuilder()
                        .contextWindow(64000)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .build()),
                dynamicResolver(profile("OpenAI", "gpt-dynamic").toBuilder()
                        .contextWindow(128000)
                        .capabilitySource(ModelCapabilitySource.RUNTIME_PROBE)
                        .build()),
                heuristicResolver(),
                new UnknownModelCapabilityResolver());

        ModelCapabilityProfile profile = resolver.resolve("OpenAI", "gpt-dynamic").orElseThrow();

        assertEquals(128000, profile.getContextWindow());
        assertEquals(ModelCapabilitySource.RUNTIME_PROBE, profile.getCapabilitySource());
    }

    /**
     * 用固定画像模拟单一来源 resolver，便于只验证组合优先级与合并行为。
     */
    private DatabaseOverrideModelCapabilityResolver databaseOverrideResolver(ModelCapabilityProfile... profiles) {
        DatabaseOverrideModelCapabilityResolver resolver = Mockito.mock(DatabaseOverrideModelCapabilityResolver.class);
        mockResolver(resolver, profiles);
        return resolver;
    }

    /**
     * 构造静态 resolver mock，便于测试中单独控制静态来源输出。
     */
    private StaticBuiltinModelCapabilityResolver staticResolver(ModelCapabilityProfile... profiles) {
        StaticBuiltinModelCapabilityResolver resolver = Mockito.mock(StaticBuiltinModelCapabilityResolver.class);
        mockResolver(resolver, profiles);
        return resolver;
    }

    /**
     * 构造动态 resolver mock，默认返回空来源以模拟没有本地缓存快照。
     */
    private DynamicDiscoveredModelCapabilityResolver dynamicResolver(ModelCapabilityProfile... profiles) {
        DynamicDiscoveredModelCapabilityResolver resolver = Mockito.mock(DynamicDiscoveredModelCapabilityResolver.class);
        mockResolver(resolver, profiles);
        return resolver;
    }

    /**
     * 构造启发式 resolver mock，便于测试中只关注优先级而不是规则细节。
     */
    private ProviderHeuristicModelCapabilityResolver heuristicResolver(ModelCapabilityProfile... profiles) {
        ProviderHeuristicModelCapabilityResolver resolver = Mockito.mock(ProviderHeuristicModelCapabilityResolver.class);
        mockResolver(resolver, profiles);
        return resolver;
    }

    /**
     * 为任意 resolver mock 统一配置 resolve/list 行为，减少测试样板代码。
     */
    private void mockResolver(ModelCapabilityResolver resolver, ModelCapabilityProfile... profiles) {
        List<ModelCapabilityProfile> profileList = List.of(profiles);
        Optional<ModelCapabilityProfile> profile = profileList.stream().findFirst();
        Mockito.when(resolver.resolve(Mockito.anyString(), Mockito.anyString())).thenReturn(profile);
        Mockito.when(resolver.listByProvider(Mockito.anyString())).thenReturn(profileList);
    }

    /**
     * 构造基础能力画像，避免每个测试重复铺满所有默认字段。
     */
    private ModelCapabilityProfile profile(String provider, String model) {
        return ModelCapabilityProfile.builder()
                .provider(provider)
                .model(model)
                .streaming(CapabilitySupport.SUPPORTED)
                .toolCalling(CapabilitySupport.SUPPORTED)
                .structuredOutput(CapabilitySupport.SUPPORTED)
                .jsonMode(CapabilitySupport.SUPPORTED)
                .vision(CapabilitySupport.UNKNOWN)
                .imageInput(CapabilitySupport.UNKNOWN)
                .imageOutput(CapabilitySupport.UNKNOWN)
                .reasoning(CapabilitySupport.UNKNOWN)
                .embeddings(CapabilitySupport.UNKNOWN)
                .rerank(CapabilitySupport.UNKNOWN)
                .codingCapability(CodingCapability.unknown())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                .build();
    }
}
