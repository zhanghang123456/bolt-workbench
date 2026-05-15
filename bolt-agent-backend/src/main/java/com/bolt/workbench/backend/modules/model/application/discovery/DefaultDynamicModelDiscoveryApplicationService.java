package com.bolt.workbench.backend.modules.model.application.discovery;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshotRepository;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCachePolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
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

        DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
        if (query != null && query.isForceRefresh()) {
            dynamicModelCache.evict(cacheKey);
            log.info("Dynamic model discovery cache evicted provider={} forceRefresh=true", provider.name());
        }
        List<ModelInfo> cachedModels = dynamicModelCache.get(cacheKey).orElse(null);
        if (cachedModels != null) {
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), cachedModels);
        }
        if (query == null || !query.isForceRefresh()) {
            List<ModelInfo> snapshotModels = providerModelSnapshotRepository.findLastSuccessful(cacheKey)
                    .map(com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot::getModels)
                    .orElse(null);
            if (snapshotModels != null && !snapshotModels.isEmpty()) {
                return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), snapshotModels);
            }
        }
        return fetchAndCache(dynamicModelProvider, context, discoveryMode);
    }

    /**
     * 目录场景也必须复用 runtime 解析链，只把解析结果转换为 adapter 所需的安全 context。
     */
    private ProviderCredentialContext resolveContext(ModelProvider provider, ModelCatalogQuery query) {
        ProviderRuntimeResolutionResult resolutionResult = providerRuntimeResolutionService.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(query == null ? null : query.getRequestContext())
                .modelSelection(new ModelSelection(provider.name(), discoveryModelName(provider)))
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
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

    private ModelDiscoveryResult fetchAndCache(DynamicModelProvider provider, ProviderCredentialContext context, ModelDiscoveryMode discoveryMode) {
        try {
            List<ModelInfo> dynamicModels = provider.fetchDynamicModels(context, false);
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            dynamicModelCache.put(cacheKey, dynamicModels, dynamicModelCachePolicy.ttlFor(provider, context));
            providerModelSnapshotRepository.saveSuccess(cacheKey, context.getCredentialSource(), dynamicModels);
            modelCatalogRefreshService.refreshDiscoveredModels(provider.name(), dynamicModels);
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), dynamicModels);
        } catch (Exception exception) {
            log.warn("Failed to fetch dynamic models for provider {}", provider.name(), exception);
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            providerModelSnapshotRepository.saveFailure(cacheKey, context.getCredentialSource(), ModelDiscoveryFailureCategory.PROVIDER_ERROR.name(), exception.getClass().getSimpleName());
            List<ModelInfo> snapshotModels = providerModelSnapshotRepository.findLastSuccessful(cacheKey)
                    .map(com.bolt.workbench.backend.modules.model.domain.discovery.ProviderModelSnapshot::getModels)
                    .orElse(List.of());
            if (!snapshotModels.isEmpty()) {
                return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), snapshotModels);
            }
            return ModelDiscoveryResult.failed(provider.name(), discoveryMode, context.hasApiKey(), ModelDiscoveryFailureCategory.PROVIDER_ERROR.name(), exception.getClass().getSimpleName());
        }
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
