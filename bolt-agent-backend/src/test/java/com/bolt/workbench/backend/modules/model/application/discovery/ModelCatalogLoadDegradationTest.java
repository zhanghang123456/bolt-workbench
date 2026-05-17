package com.bolt.workbench.backend.modules.model.application.discovery;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecorder;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationUsage;
import com.bolt.workbench.backend.modules.model.application.metrics.ModelCatalogLoadMetricsRecorder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionService;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotRepository;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCachePolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ModelCatalogLoadDegradationTest {

    /**
     * Redis 命中时直接返回缓存模型，且不会继续访问 PG snapshot。
     */
    @Test
    void shouldUseRedisCacheWhenAvailable() {
        CapturingCache cache = new CapturingCache(List.of(model("redis-model")));
        CapturingSnapshotRepository snapshotRepository = new CapturingSnapshotRepository(List.of(model("pg-model")), false);
        DefaultDynamicModelDiscoveryApplicationService service = service(cache, snapshotRepository, mock(ProviderTaskFallbackService.class));

        ModelDiscoveryResult result = service.discover(provider(false), query());

        assertThat(result.getSource()).isEqualTo(ModelCatalogLoadSource.REDIS_CACHE);
        assertThat(result.getDynamicModels()).extracting(ModelInfo::getName).containsExactly("redis-model");
        assertThat(snapshotRepository.findCalls).isZero();
    }

    /**
     * Redis miss 后读取 PG snapshot，并记录 PG_SNAPSHOT_USED 降级事件。
     */
    @Test
    void shouldUsePgSnapshotWhenRedisMisses() {
        ProviderTaskFallbackService fallbackService = mock(ProviderTaskFallbackService.class);
        DefaultDynamicModelDiscoveryApplicationService service = service(
                new CapturingCache(List.of()),
                new CapturingSnapshotRepository(List.of(model("pg-model")), false),
                fallbackService);

        ModelDiscoveryResult result = service.discover(provider(false), query());

        assertThat(result.getSource()).isEqualTo(ModelCatalogLoadSource.PG_SNAPSHOT);
        assertThat(result.getDynamicModels()).extracting(ModelInfo::getName).containsExactly("pg-model");
        verify(fallbackService).recordOutcome(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                org.mockito.Mockito.eq(ProviderTaskFallbackOutcome.PG_SNAPSHOT_USED),
                any(),
                any(),
                any());
    }

    /**
     * Redis 异常同样降级到 PG snapshot，异常不会向 `/api/models` 传播。
     */
    @Test
    void shouldUsePgSnapshotWhenRedisFails() {
        DefaultDynamicModelDiscoveryApplicationService service = service(
                new CapturingCache(null, true),
                new CapturingSnapshotRepository(List.of(model("pg-model")), false),
                mock(ProviderTaskFallbackService.class));

        ModelDiscoveryResult result = service.discover(provider(false), query());

        assertThat(result.getSource()).isEqualTo(ModelCatalogLoadSource.PG_SNAPSHOT);
        assertThat(result.getDynamicModels()).extracting(ModelInfo::getName).containsExactly("pg-model");
    }

    /**
     * Redis 与 PG 均失败时返回 static catalog 来源，由上层继续合并 provider.staticModels。
     */
    @Test
    void shouldFallbackToStaticCatalogWhenRedisAndPgFail() {
        ProviderTaskFallbackService fallbackService = mock(ProviderTaskFallbackService.class);
        DefaultDynamicModelDiscoveryApplicationService service = service(
                new CapturingCache(null, true),
                new CapturingSnapshotRepository(List.of(), true),
                fallbackService);

        ModelDiscoveryResult result = service.discover(provider(false), query());

        assertThat(result.getSource()).isEqualTo(ModelCatalogLoadSource.STATIC_CATALOG);
        assertThat(result.getDynamicModels()).isEmpty();
        verify(fallbackService).recordOutcome(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                org.mockito.Mockito.eq(ProviderTaskFallbackOutcome.STATIC_CATALOG_USED),
                any(),
                any(),
                any());
    }

    /**
     * 普通目录加载在 Redis/PG miss 后不主动请求远端 provider，避免每次 `/api/models` 都触发外部调用。
     */
    @Test
    void shouldNotFetchRemoteProviderWhenCacheAndSnapshotMissWithoutForceRefresh() {
        TestDynamicProvider provider = provider(false);
        DefaultDynamicModelDiscoveryApplicationService service = service(
                new CapturingCache(List.of()),
                new CapturingSnapshotRepository(List.of(), false),
                mock(ProviderTaskFallbackService.class));

        ModelDiscoveryResult result = service.discover(provider, query());

        assertThat(result.getSource()).isEqualTo(ModelCatalogLoadSource.STATIC_CATALOG);
        assertThat(provider.fetchCalls).isZero();
    }

    private DefaultDynamicModelDiscoveryApplicationService service(
            DynamicModelCache cache,
            ProviderModelSnapshotRepository snapshotRepository,
            ProviderTaskFallbackService fallbackService) {
        ProviderRuntimeResolutionService runtimeResolutionService = command -> ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(ProviderRuntimeProfile.builder()
                        .provider(command.getModelSelection().getProvider())
                        .model(command.getModelSelection().getModel())
                        .endpoint(ProviderEndpoint.builder().baseUrl("https://safe.example/v1").build())
                        .runtimeCredential(ProviderRuntimeCredential.builder()
                                .provider(command.getModelSelection().getProvider())
                                .source(CredentialSource.SERVER_ENV)
                                .apiKey("sk-test-secret")
                                .build())
                        .build())
                .build();
        return new DefaultDynamicModelDiscoveryApplicationService(
                runtimeResolutionService,
                cache,
                new DynamicModelCachePolicy(),
                snapshotRepository,
                (provider, models) -> {
                    // 测试只关注加载来源，不需要刷新 capability catalog。
                },
                new CapturingInvocationRecorder(),
                fallbackService,
                new ModelCatalogLoadMetricsRecorder(new SimpleMeterRegistry()));
    }

    private ModelCatalogQuery query() {
        return new ModelCatalogQuery(new RequestContext("trace-1", "request-1", "conversation-1", null, null, Map.of(), Map.of()), false);
    }

    private TestDynamicProvider provider(boolean localRuntime) {
        return new TestDynamicProvider(localRuntime);
    }

    private ModelInfo model(String name) {
        return new ModelInfo(name, name, "OpenAI", 128000, 16384);
    }

    private static class TestDynamicProvider implements DynamicModelProvider {
        private final boolean localRuntime;
        private int fetchCalls;

        private TestDynamicProvider(boolean localRuntime) {
            this.localRuntime = localRuntime;
        }

        @Override
        public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
            fetchCalls++;
            return List.of(new ModelInfo("remote-model", "remote-model", name(), 128000, 16384));
        }

        @Override
        public String name() {
            return "OpenAI";
        }

        @Override
        public List<ModelInfo> staticModels() {
            return List.of(new ModelInfo("static-model", "static-model", name(), 128000, 16384));
        }

        @Override
        public ProviderInfo providerInfo() {
            return new ProviderInfo(name(), staticModels(), null, null, null);
        }

        @Override
        public ProviderRuntimeConfig runtimeConfig() {
            return ProviderRuntimeConfig.builder()
                    .modelDiscoveryMode(localRuntime ? ModelDiscoveryMode.LOCAL : ModelDiscoveryMode.CREDENTIAL_REQUIRED)
                    .build();
        }

        @Override
        public ProviderCapabilities capabilities() {
            return new ProviderCapabilities(true, true, false, true, localRuntime, !localRuntime);
        }
    }

    private static class CapturingCache implements DynamicModelCache {
        private final List<ModelInfo> models;
        private final boolean failRead;

        private CapturingCache(List<ModelInfo> models) {
            this(models, false);
        }

        private CapturingCache(List<ModelInfo> models, boolean failRead) {
            this.models = models;
            this.failRead = failRead;
        }

        @Override
        public Optional<List<ModelInfo>> get(DynamicModelCacheKey key) {
            if (failRead) {
                throw new IllegalStateException("redis down");
            }
            return models == null || models.isEmpty() ? Optional.empty() : Optional.of(models);
        }

        @Override
        public void put(DynamicModelCacheKey key, List<ModelInfo> models, Duration ttl) {
        }

        @Override
        public void evict(DynamicModelCacheKey key) {
        }

        @Override
        public void evictProvider(String providerName) {
        }
    }

    private static class CapturingSnapshotRepository implements ProviderModelSnapshotRepository {
        private final List<ModelInfo> models;
        private final boolean failRead;
        private int findCalls;

        private CapturingSnapshotRepository(List<ModelInfo> models, boolean failRead) {
            this.models = models;
            this.failRead = failRead;
        }

        @Override
        public void saveSuccess(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, List<ModelInfo> models) {
        }

        @Override
        public void saveFailure(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, String failureCode, String failureMessage) {
        }

        @Override
        public Optional<ProviderModelSnapshot> findLastSuccessful(DynamicModelCacheKey cacheKey) {
            findCalls++;
            if (failRead) {
                throw new IllegalStateException("pg down");
            }
            return models == null || models.isEmpty()
                    ? Optional.empty()
                    : Optional.of(ProviderModelSnapshot.builder().models(models).build());
        }
    }

    private static class CapturingInvocationRecorder implements ProviderInvocationRecorder {
        @Override
        public ProviderInvocationAttempt begin(ProviderInvocationRecordCommand command) {
            return ProviderInvocationAttempt.builder()
                    .traceId(command.getTraceId())
                    .useCase(command.getUseCase())
                    .provider(command.getProvider())
                    .model(command.getModel())
                    .metadata(command.getMetadata())
                    .build();
        }

        @Override
        public void recordSuccess(ProviderInvocationAttempt attempt, ProviderInvocationUsage usage, Map<String, Object> metadata) {
        }

        @Override
        public void recordFailure(ProviderInvocationAttempt attempt, Throwable error) {
        }
    }
}
