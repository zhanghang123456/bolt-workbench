package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.application.capability.DefaultModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationMode;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityViolation;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCachePolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一组装模型目录输出，把静态/动态模型、能力画像与校验结果收口到单一应用服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelCatalogApplicationService {

    private final ProviderApplicationService providerApplicationService;
    private final DynamicModelCache dynamicModelCache;
    private final DynamicModelCachePolicy dynamicModelCachePolicy;
    private final DefaultModelCapabilityApplicationService modelCapabilityApplicationService;
    private final ModelCapabilityValidationService modelCapabilityValidationService;

    /**
     * 聚合所有已启用 provider 的目录数据，并保持旧响应仍以扁平 `modelList` 为主。
     */
    public ModelListResult getAllModels(ModelCatalogQuery query) {
        Map<String, ProviderSettingDto> providerSettings = providerApplicationService.resolveProviderSettings(query.getRequestContext());
        List<ModelProvider> allProviders = providerApplicationService.allProviders();
        List<ModelInfo> modelList = new ArrayList<>();
        Map<String, ModelCapabilityProfile> capabilityProfiles = new LinkedHashMap<>();
        Map<String, ModelCapabilityValidationResult> validationResults = new LinkedHashMap<>();
        Map<String, ModelDiscoveryResult> discoveryResults = new LinkedHashMap<>();

        for (ModelProvider provider : allProviders) {
            if (!isEnabled(provider, providerSettings)) {
                continue;
            }
            CatalogBuildResult catalogBuildResult = buildCatalogModels(provider, query);
            discoveryResults.put(provider.name(), catalogBuildResult.discoveryResult());
            appendCatalogScope(
                    provider.name(),
                    catalogBuildResult.models(),
                    query,
                    modelList,
                    capabilityProfiles,
                    validationResults);
        }

        modelList.sort(Comparator.comparing(ModelInfo::getName));
        return new ModelListResult(
                List.copyOf(modelList),
                providerApplicationService.allProviderInfos(),
                providerApplicationService.defaultProviderInfo(),
                Map.copyOf(capabilityProfiles),
                Map.copyOf(validationResults),
                Map.copyOf(discoveryResults));
    }

    /**
     * 聚合单个 provider 的目录数据，并复用统一的能力校验与动态模型缓存逻辑。
     */
    public ModelListResult getModelsByProvider(String providerName, ModelCatalogQuery query) {
        ModelProvider provider;
        try {
            provider = providerApplicationService.requireProvider(providerName);
        } catch (BizException exception) {
            if (ErrorCodes.INVALID_PROVIDER.equals(exception.getCode())) {
                return emptyCatalogResult(query == null ? null : query.getRequestContext());
            }
            throw exception;
        }
        List<ModelInfo> modelList = new ArrayList<>();
        Map<String, ModelCapabilityProfile> capabilityProfiles = new LinkedHashMap<>();
        Map<String, ModelCapabilityValidationResult> validationResults = new LinkedHashMap<>();
        Map<String, ModelDiscoveryResult> discoveryResults = new LinkedHashMap<>();

        CatalogBuildResult catalogBuildResult = buildCatalogModels(provider, query);
        discoveryResults.put(provider.name(), catalogBuildResult.discoveryResult());
        appendCatalogScope(
                provider.name(),
                catalogBuildResult.models(),
                query,
                modelList,
                capabilityProfiles,
                validationResults);

        modelList.sort(Comparator.comparing(ModelInfo::getName));
        return new ModelListResult(
                List.copyOf(modelList),
                providerApplicationService.allProviderInfos(),
                providerApplicationService.defaultProviderInfo(),
                Map.copyOf(capabilityProfiles),
                Map.copyOf(validationResults),
                Map.copyOf(discoveryResults));
    }

    /**
     * 合并静态模型、动态模型与 capability-only 模型，确保 DB override 也能体现在目录里。
     */
    private CatalogBuildResult buildCatalogModels(ModelProvider provider, ModelCatalogQuery query) {
        List<ModelInfo> staticModels = new ArrayList<>(provider.staticModels());
        ModelDiscoveryResult discoveryResult = loadDynamicModels(provider, query);
        List<ModelInfo> mergedModels = new ArrayList<>(mergePreferDynamic(discoveryResult.getDynamicModels(), staticModels));
        Map<String, ModelInfo> modelsByKey = new LinkedHashMap<>();

        for (ModelInfo modelInfo : mergedModels) {
            modelsByKey.put(composeKey(modelInfo.getProvider(), modelInfo.getName()), modelInfo);
        }
        for (ModelCapabilityProfile capabilityProfile : modelCapabilityApplicationService.listCapabilities(provider.name())) {
            String key = composeKey(provider.name(), capabilityProfile.getModel());
            modelsByKey.putIfAbsent(key, toModelInfo(capabilityProfile));
        }
        return new CatalogBuildResult(new ArrayList<>(modelsByKey.values()), discoveryResult);
    }

    /**
     * 单 Provider 目录构建结果，避免动态发现状态在合并模型时丢失。
     */
    private record CatalogBuildResult(List<ModelInfo> models, ModelDiscoveryResult discoveryResult) {
    }

    /**
     * 对单个目录范围执行能力校验；warn 只记录结果，strict 仅保留满足要求的模型。
     */
    private void appendCatalogScope(
            String scope,
            List<ModelInfo> scopeModels,
            ModelCatalogQuery query,
            List<ModelInfo> selectedModels,
            Map<String, ModelCapabilityProfile> capabilityProfiles,
            Map<String, ModelCapabilityValidationResult> validationResults) {
        ModelCapabilityRequirement requirement = query.getCapabilityRequirement();
        ModelCapabilityValidationMode validationMode = modelCapabilityValidationService.resolveMode(query.getValidationMode());
        Map<String, List<ModelCapabilityViolation>> violationsByModel = new LinkedHashMap<>();
        int acceptedCount = 0;

        for (ModelInfo modelInfo : scopeModels) {
            ModelCapabilityProfile capabilityProfile = modelCapabilityApplicationService.getCapability(
                    modelInfo.getProvider(),
                    modelInfo.getName());
            ModelCapabilityValidationResult validationResult = modelCapabilityValidationService.validate(
                    modelInfo.getProvider(),
                    modelInfo.getName(),
                    capabilityProfile,
                    requirement,
                    query.getValidationMode());

            if (validationMode == ModelCapabilityValidationMode.STRICT
                    && requirement != null
                    && requirement.requiresCapabilityCheck()
                    && validationResult.hasViolations()) {
                violationsByModel.put(composeKey(modelInfo.getProvider(), modelInfo.getName()), validationResult.getViolations());
                continue;
            }

            selectedModels.add(modelInfo);
            acceptedCount++;
            capabilityProfiles.put(composeKey(modelInfo.getProvider(), modelInfo.getName()), capabilityProfile);
            if (validationResult.hasWarnings() || validationResult.hasViolations()) {
                validationResults.put(composeKey(modelInfo.getProvider(), modelInfo.getName()), validationResult);
            }
        }

        if (acceptedCount == 0 && requirement != null && requirement.requiresCapabilityCheck()) {
            modelCapabilityValidationService.throwIfStrictRejected(scope, query.getValidationMode(), requirement, violationsByModel);
        }
    }

    /**
     * 动态模型查询失败时保持旧目录可用，只记录日志并回退到静态模型。
     */
    private ModelDiscoveryResult loadDynamicModels(ModelProvider provider, ModelCatalogQuery query) {
        ModelDiscoveryMode discoveryMode = resolveDiscoveryMode(provider);
        if (!(provider instanceof DynamicModelProvider dynamicModelProvider)) {
            return ModelDiscoveryResult.notAttempted(provider.name(), ModelDiscoveryMode.STATIC_ONLY, "DYNAMIC_DISCOVERY_UNSUPPORTED");
        }
        ProviderCredentialContext context;
        try {
            context = providerApplicationService.resolveCredentialContext(
                provider.name(),
                query.getRequestContext(),
                Map.of());
        } catch (BizException exception) {
            if (supportsPublicDynamicDiscovery(provider)) {
                log.info(
                        "Fallback to public dynamic model discovery for provider={} without credential, code={}",
                        provider.name(),
                        exception.getCode());
                context = ProviderCredentialContext.builder()
                        .providerName(provider.name())
                        .baseUrl(provider.runtimeConfig() == null ? null : provider.runtimeConfig().getDefaultBaseUrl())
                        .build();
            } else
            if (isCredentialDiscoveryFailure(exception)) {
                log.info(
                        "Skip dynamic model discovery for provider={} because credential is unavailable for catalog listing, code={}",
                        provider.name(),
                        exception.getCode());
                return ModelDiscoveryResult.notAttempted(provider.name(), discoveryMode, exception.getCode());
            }
            else {
                throw exception;
            }
        }
        log.info(
                "Dynamic model discovery context provider={} source={} hasApiKey={} hasBaseUrl={} publicDiscovery={}",
                provider.name(),
                context.getCredentialSource(),
                context.hasApiKey(),
                context.hasBaseUrl(),
                supportsPublicDynamicDiscovery(provider));
        DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
        if (query.isForceRefresh()) {
            dynamicModelCache.evict(cacheKey);
            log.info("Dynamic model discovery cache evicted provider={} forceRefresh=true", provider.name());
        }
        List<ModelInfo> cachedModels = dynamicModelCache.get(cacheKey).orElse(null);
        if (cachedModels != null) {
            log.info(
                    "Dynamic model discovery cache hit provider={} modelCount={}",
                    provider.name(),
                    cachedModels.size());
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), cachedModels);
        }
        log.info("Dynamic model discovery cache miss provider={}", provider.name());
        return fetchAndCache(dynamicModelProvider, context, discoveryMode);
    }

    /**
     * 统一包裹动态发现与缓存写入，避免 provider 适配器异常直接中断目录查询。
     */
    private ModelDiscoveryResult fetchAndCache(DynamicModelProvider provider, ProviderCredentialContext context, ModelDiscoveryMode discoveryMode) {
        try {
            List<ModelInfo> dynamicModels = provider.fetchDynamicModels(context, false);
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            dynamicModelCache.put(cacheKey, dynamicModels, dynamicModelCachePolicy.ttlFor(provider));
            log.info(
                    "Dynamic model discovery fetched provider={} modelCount={} credentialSource={}",
                    provider.name(),
                    dynamicModels.size(),
                    context.getCredentialSource());
            return ModelDiscoveryResult.succeeded(provider.name(), discoveryMode, context.hasApiKey(), dynamicModels);
        } catch (Exception exception) {
            log.warn("Failed to fetch dynamic models for provider {}", provider.name(), exception);
            return ModelDiscoveryResult.failed(provider.name(), discoveryMode, context.hasApiKey(), "DYNAMIC_DISCOVERY_FAILED", exception.getClass().getSimpleName());
        }
    }

    /**
     * 目录全量查询仍遵循 legacy provider setting 开关，避免前端隐藏 provider 又被重新列出。
     */
    private boolean isEnabled(ModelProvider provider, Map<String, ProviderSettingDto> providerSettings) {
        if (providerSettings == null || providerSettings.isEmpty()) {
            return true;
        }
        ProviderSettingDto setting = providerSettings.get(provider.name());
        return setting != null && Boolean.TRUE.equals(setting.getEnabled());
    }

    /**
     * 同名模型优先采用动态发现结果，保持与旧前端避免重复选项的兼容约束一致。
     */
    private List<ModelInfo> mergePreferDynamic(List<ModelInfo> dynamicModels, List<ModelInfo> staticModels) {
        Map<String, ModelInfo> merged = new LinkedHashMap<>();
        for (ModelInfo dynamicModel : dynamicModels) {
            merged.put(composeKey(dynamicModel.getProvider(), dynamicModel.getName()), dynamicModel);
        }
        for (ModelInfo staticModel : staticModels) {
            merged.putIfAbsent(composeKey(staticModel.getProvider(), staticModel.getName()), staticModel);
        }
        return List.copyOf(merged.values());
    }

    /**
     * 当模型只存在于能力目录时合成最小兼容项，保证目录仍能输出旧字段。
     */
    private ModelInfo toModelInfo(ModelCapabilityProfile capabilityProfile) {
        return new ModelInfo(
                capabilityProfile.getModel(),
                capabilityProfile.getModel(),
                capabilityProfile.getProvider(),
                capabilityProfile.getContextWindow(),
                capabilityProfile.getMaxOutputTokens());
    }

    /**
     * 统一目录内部索引键格式，避免模型/能力结果在多处重复拼接。
     */
    private String composeKey(String provider, String model) {
        return provider + ":" + model;
    }

    /**
     * 旧前端 provider 面板里可能存在后端尚未实现的 provider；目录接口此时返回空列表而不是 400。
     */
    private ModelListResult emptyCatalogResult(RequestContext requestContext) {
        return new ModelListResult(
                List.of(),
                providerApplicationService.allProviderInfos(),
                providerApplicationService.defaultProviderInfo(),
                Map.of(),
                Map.of(),
                Map.of());
    }

    /**
     * 模型目录缺 credential 时应退化为静态/已知目录，而不是把整个 models API 打成 401。
     */
    private boolean isCredentialDiscoveryFailure(BizException exception) {
        if (exception == null || exception.getCode() == null) {
            return false;
        }
        return ErrorCodes.CREDENTIAL_NOT_FOUND.equals(exception.getCode())
                || ErrorCodes.CREDENTIAL_INVALID.equals(exception.getCode());
    }

    /**
     * 少数 provider 的模型目录本身是公开接口，目录场景下可不依赖用户 credential。
     */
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
