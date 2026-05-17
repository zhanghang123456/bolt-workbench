package com.bolt.workbench.backend.modules.model.application.discovery;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecorder;
import com.bolt.workbench.backend.modules.model.application.metrics.ModelCatalogLoadMetricsRecorder;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotRepository;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCachePolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 默认动态模型发现应用服务：先解析 runtime profile，再调用 provider adapter 拉取模型。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DefaultDynamicModelDiscoveryApplicationService implements DynamicModelDiscoveryApplicationService {

    private final ProviderRuntimeResolutionService providerRuntimeResolutionService;
    private final DynamicModelCache dynamicModelCache;
    private final DynamicModelCachePolicy dynamicModelCachePolicy;
    private final ProviderModelSnapshotRepository providerModelSnapshotRepository;
    private final ModelCatalogRefreshService modelCatalogRefreshService;
    private final ProviderInvocationRecorder providerInvocationRecorder;
    private final ProviderTaskFallbackService providerTaskFallbackService;
    private final ModelCatalogLoadMetricsRecorder modelCatalogLoadMetricsRecorder;

    @Override
    public ModelDiscoveryResult discover(ModelProvider provider, ModelCatalogQuery query) {
        ModelDiscoveryMode discoveryMode = resolveDiscoveryMode(provider);
        if (!(provider instanceof DynamicModelProvider dynamicModelProvider)) {
            return ModelDiscoveryResult.notAttempted(provider.name(), ModelDiscoveryMode.STATIC_ONLY, ModelDiscoveryFailureCategory.UNSUPPORTED.name());
        }
        ProviderCredentialContext context;
        try {
            context = resolveContext(provider, query);
        } catch (BizException exception) {
            if (supportsPublicDynamicDiscovery(provider)) {
                context = publicDiscoveryContext(provider);
            } else if (isCredentialDiscoveryFailure(exception)) {
                log.info("Skip dynamic model discovery provider={} category={} code={}", provider.name(), ModelDiscoveryFailureCategory.CREDENTIAL_MISSING, exception.getCode());
                return ModelDiscoveryResult.notAttempted(provider.name(), discoveryMode, exception.getCode());
            } else {
                throw exception;
            }
        }

        Instant startedAt = Instant.now();
        DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
        if (query != null && query.isForceRefresh()) {
            dynamicModelCache.evict(cacheKey);
            log.info("Dynamic model discovery cache evicted provider={} forceRefresh=true", provider.name());
            return fetchAndCache(dynamicModelProvider, context, discoveryMode, query, startedAt);
        }
        List<ModelInfo> cachedModels = readCache(cacheKey, provider.name());
        if (cachedModels != null && !cachedModels.isEmpty()) {
            recordCatalogLoadInvocation(provider.name(), discoveryModelName(provider), query, ModelCatalogLoadSource.REDIS_CACHE, "COMPLETED", startedAt);
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), ModelCatalogLoadSource.REDIS_CACHE, cachedModels);
        }
        List<ModelInfo> snapshotModels = readSnapshot(cacheKey, provider.name());
        if (snapshotModels != null && !snapshotModels.isEmpty()) {
            recordCatalogFallback(provider.name(), discoveryModelName(provider), query, ProviderTaskFallbackOutcome.PG_SNAPSHOT_USED, "redis-miss");
            recordCatalogLoadInvocation(provider.name(), discoveryModelName(provider), query, ModelCatalogLoadSource.PG_SNAPSHOT, "COMPLETED", startedAt);
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), ModelCatalogLoadSource.PG_SNAPSHOT, snapshotModels);
        }
        recordCatalogFallback(provider.name(), discoveryModelName(provider), query, ProviderTaskFallbackOutcome.STATIC_CATALOG_USED, "snapshot-unavailable");
        recordCatalogLoadInvocation(provider.name(), discoveryModelName(provider), query, ModelCatalogLoadSource.STATIC_CATALOG, "COMPLETED", startedAt);
        return ModelDiscoveryResult.staticCatalog(provider.name(), discoveryMode, context.hasApiKey(), ModelDiscoveryFailureCategory.CACHE_MISS.name());
    }

    /**
     * 目录场景也必须复用 runtime 解析链，只把解析结果转换为 adapter 所需的安全 context。
     */
    private ProviderCredentialContext resolveContext(ModelProvider provider, ModelCatalogQuery query) {
        ProviderRuntimeResolutionResult resolutionResult = providerRuntimeResolutionService.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(query == null ? null : query.getRequestContext())
                .modelSelection(new ModelSelection(provider.name(), discoveryModelName(provider)))
                .useCase(ProviderRuntimeUseCase.MODEL_CATALOG_LOAD)
                .requestBody(Map.of())
                .build());
        ProviderRuntimeProfile runtimeProfile = resolutionResult.getRuntimeProfile();
        ProviderRuntimeCredential credential = runtimeProfile.getRuntimeCredential();
        ProviderEndpoint endpoint = runtimeProfile.getEndpoint();
        return ProviderCredentialContext.builder()
                .providerName(provider.name())
                .apiKey(credential == null ? null : credential.getApiKey())
                .baseUrl(endpoint == null ? null : endpoint.getBaseUrl())
                .rawSettings(runtimeProfile.getProviderOptions() == null ? Map.of() : runtimeProfile.getProviderOptions())
                .credentialSource(credential == null ? CredentialSource.UNKNOWN : credential.getSource())
                .providerProfileId(runtimeProfile.getProfileId() == null ? null : runtimeProfile.getProfileId().getValue())
                .resolvedScope(runtimeProfile.getResolvedScope())
                .build();
    }

    private ModelDiscoveryResult fetchAndCache(
            DynamicModelProvider provider,
            ProviderCredentialContext context,
            ModelDiscoveryMode discoveryMode,
            ModelCatalogQuery query,
            Instant startedAt) {
        RequestContext requestContext = query == null ? null : query.getRequestContext();
        ProviderInvocationAttempt invocationAttempt = providerInvocationRecorder.begin(ProviderInvocationRecordCommand.builder()
                .traceId(requestContext == null ? null : requestContext.getTraceId())
                .runId(requestContext == null ? null : requestContext.getRequestId())
                .conversationId(requestContext == null ? null : requestContext.getConversationId())
                .useCase(ProviderRuntimeUseCase.MODEL_CATALOG_LOAD)
                .provider(provider.name())
                .model(discoveryModelName(provider))
                .metadata(Map.of("discoveryMode", discoveryMode.name()))
                .build());
        try {
            List<ModelInfo> dynamicModels = provider.fetchDynamicModels(context, false);
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            dynamicModelCache.put(cacheKey, dynamicModels, dynamicModelCachePolicy.ttlFor(provider, context));
            providerModelSnapshotRepository.saveSuccess(cacheKey, context.getCredentialSource(), dynamicModels);
            modelCatalogRefreshService.refreshDiscoveredModels(provider.name(), dynamicModels);
            providerInvocationRecorder.recordSuccess(
                    invocationAttempt,
                    null,
                    Map.of("modelCount", dynamicModels == null ? 0 : dynamicModels.size()));
            modelCatalogLoadMetricsRecorder.record(provider.name(), ModelCatalogLoadSource.RUNTIME_DISCOVERY, "COMPLETED", elapsedSince(startedAt));
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), ModelCatalogLoadSource.RUNTIME_DISCOVERY, dynamicModels);
        } catch (Exception exception) {
            providerInvocationRecorder.recordFailure(invocationAttempt, exception);
            log.warn("Failed to fetch dynamic models for provider {} errorType={}", provider.name(), exception.getClass().getSimpleName());
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            saveFailureSnapshot(cacheKey, context.getCredentialSource(), exception);
            List<ModelInfo> snapshotModels = readSnapshot(cacheKey, provider.name());
            if (!snapshotModels.isEmpty()) {
                recordCatalogFallback(provider.name(), discoveryModelName(provider), query, ProviderTaskFallbackOutcome.PG_SNAPSHOT_USED, "provider-fetch-failed");
                modelCatalogLoadMetricsRecorder.record(provider.name(), ModelCatalogLoadSource.PG_SNAPSHOT, "COMPLETED", elapsedSince(startedAt));
                return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), ModelCatalogLoadSource.PG_SNAPSHOT, snapshotModels);
            }
            recordCatalogFallback(provider.name(), discoveryModelName(provider), query, ProviderTaskFallbackOutcome.STATIC_CATALOG_USED, "provider-fetch-failed");
            modelCatalogLoadMetricsRecorder.record(provider.name(), ModelCatalogLoadSource.STATIC_CATALOG, "COMPLETED", elapsedSince(startedAt));
            return ModelDiscoveryResult.staticCatalog(provider.name(), discoveryMode, context.hasApiKey(), ModelDiscoveryFailureCategory.PROVIDER_ERROR.name());
        }
    }

    /**
     * Redis/cache 异常只作为降级信号处理，禁止导致 `/api/models` 整体失败。
     */
    private List<ModelInfo> readCache(DynamicModelCacheKey cacheKey, String providerName) {
        try {
            return dynamicModelCache.get(cacheKey).orElse(null);
        } catch (RuntimeException exception) {
            log.warn("Dynamic model cache read failed provider={} errorType={}", providerName, exception.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * PG snapshot 异常同样只触发 static catalog 兜底，不向外传播持久化异常。
     */
    private List<ModelInfo> readSnapshot(DynamicModelCacheKey cacheKey, String providerName) {
        try {
            return providerModelSnapshotRepository.findLastSuccessful(cacheKey)
                    .map(com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot::getModels)
                    .orElse(List.of());
        } catch (RuntimeException exception) {
            log.warn("Provider model snapshot read failed provider={} errorType={}", providerName, exception.getClass().getSimpleName());
            return List.of();
        }
    }

    /**
     * 保存失败快照只作为诊断 side effect，失败时不得影响后续 PG/static 降级。
     */
    private void saveFailureSnapshot(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, Exception exception) {
        try {
            providerModelSnapshotRepository.saveFailure(
                    cacheKey,
                    credentialSource,
                    ModelDiscoveryFailureCategory.PROVIDER_ERROR.name(),
                    exception.getClass().getSimpleName());
        } catch (RuntimeException saveException) {
            log.warn("Provider model snapshot failure save skipped errorType={}", saveException.getClass().getSimpleName());
        }
    }

    /**
     * 数据源降级事件复用任务级 fallback 记录器，只保存 provider/model/outcome 等安全事实。
     */
    private void recordCatalogFallback(
            String providerName,
            String modelName,
            ModelCatalogQuery query,
            ProviderTaskFallbackOutcome outcome,
            String reason) {
        providerTaskFallbackService.recordOutcome(
                query == null ? null : query.getRequestContext(),
                ProviderRuntimeUseCase.MODEL_CATALOG_LOAD,
                null,
                new ModelSelection(providerName, modelName),
                providerName,
                null,
                outcome,
                ProviderFailureCategory.UNKNOWN,
                reason,
                Map.of("source", outcome.name()));
    }

    /**
     * 为非远端数据源加载补齐 invocation 审计，保持目录加载与 provider 调用同样可观测。
     */
    private void recordCatalogLoadInvocation(
            String providerName,
            String modelName,
            ModelCatalogQuery query,
            ModelCatalogLoadSource source,
            String status,
            Instant startedAt) {
        RequestContext requestContext = query == null ? null : query.getRequestContext();
        ProviderInvocationAttempt attempt = providerInvocationRecorder.begin(ProviderInvocationRecordCommand.builder()
                .traceId(requestContext == null ? null : requestContext.getTraceId())
                .runId(requestContext == null ? null : requestContext.getRequestId())
                .conversationId(requestContext == null ? null : requestContext.getConversationId())
                .useCase(ProviderRuntimeUseCase.MODEL_CATALOG_LOAD)
                .provider(providerName)
                .model(modelName)
                .metadata(Map.of("source", source.name()))
                .build());
        providerInvocationRecorder.recordSuccess(attempt, null, Map.of("source", source.name()));
        modelCatalogLoadMetricsRecorder.record(providerName, source, status, elapsedSince(startedAt));
    }

    /**
     * 统一计算目录加载耗时，空开始时间按零耗时处理以保持 metrics fail-safe。
     */
    private Duration elapsedSince(Instant startedAt) {
        return startedAt == null ? Duration.ZERO : Duration.between(startedAt, Instant.now());
    }

    private ProviderCredentialContext publicDiscoveryContext(ModelProvider provider) {
        return ProviderCredentialContext.builder()
                .providerName(provider.name())
                .baseUrl(provider.runtimeConfig() == null ? null : provider.runtimeConfig().getDefaultBaseUrl())
                .credentialSource(CredentialSource.UNKNOWN)
                .build();
    }

    private String discoveryModelName(ModelProvider provider) {
        return provider.staticModels() == null || provider.staticModels().isEmpty()
                ? provider.name() + "-catalog-discovery"
                : provider.staticModels().getFirst().getName();
    }

    private boolean isCredentialDiscoveryFailure(BizException exception) {
        if (exception == null || exception.getCode() == null) {
            return false;
        }
        return ErrorCodes.CREDENTIAL_NOT_FOUND.equals(exception.getCode())
                || ErrorCodes.CREDENTIAL_INVALID.equals(exception.getCode());
    }

    private boolean supportsPublicDynamicDiscovery(ModelProvider provider) {
        ModelDiscoveryMode discoveryMode = resolveDiscoveryMode(provider);
        return discoveryMode == ModelDiscoveryMode.PUBLIC || discoveryMode == ModelDiscoveryMode.LOCAL;
    }

    private ModelDiscoveryMode resolveDiscoveryMode(ModelProvider provider) {
        if (provider == null || provider.runtimeConfig() == null) {
            return ModelDiscoveryMode.CREDENTIAL_REQUIRED;
        }
        return provider.runtimeConfig().effectiveModelDiscoveryMode();
    }
}
