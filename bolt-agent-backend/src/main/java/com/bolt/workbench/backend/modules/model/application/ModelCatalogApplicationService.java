package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.capability.DefaultModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationMode;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityViolation;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 统一组装模型目录输出，把 provider registry、静态模型与能力画像收口到单一应用服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelCatalogApplicationService {

    private final ProviderApplicationService providerApplicationService;
    private final DefaultModelCapabilityApplicationService modelCapabilityApplicationService;
    private final ModelCapabilityValidationService modelCapabilityValidationService;

    /**
     * 聚合所有 provider 的静态目录数据，并保持旧响应仍以扁平 `modelList` 为主。
     */
    public ModelListResult getAllModels(ModelCatalogQuery query) {
        List<ModelProvider> allProviders = providerApplicationService.allProviders();
        List<ModelInfo> modelList = new ArrayList<>();
        Map<String, ModelCapabilityProfile> capabilityProfiles = new LinkedHashMap<>();
        Map<String, ModelCapabilityValidationResult> validationResults = new LinkedHashMap<>();

        for (ModelProvider provider : allProviders) {
            CatalogBuildResult catalogBuildResult = buildStaticCatalogModels(provider);
            appendCatalogScope(
                    provider.name(),
                    catalogBuildResult.models(),
                    catalogBuildResult.capabilityProfiles(),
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
                Map.copyOf(validationResults));
    }

    /**
     * 聚合单个 provider 的静态目录数据，并复用统一的能力校验入口。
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

        CatalogBuildResult catalogBuildResult = buildStaticCatalogModels(provider);
        appendCatalogScope(
                provider.name(),
                catalogBuildResult.models(),
                catalogBuildResult.capabilityProfiles(),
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
                Map.copyOf(validationResults));
    }

    /**
     * 合并静态模型与 capability-only 模型，避免目录加载触发任何远端发现或缓存读写。
     */
    private CatalogBuildResult buildStaticCatalogModels(ModelProvider provider) {
        List<ModelInfo> mergedModels = provider.staticModels() == null
                ? new ArrayList<>()
                : new ArrayList<>(provider.staticModels());
        Map<String, ModelInfo> modelsByKey = new LinkedHashMap<>();
        Map<String, ModelCapabilityProfile> resolvedCapabilities = new LinkedHashMap<>();

        for (ModelInfo modelInfo : mergedModels) {
            modelsByKey.put(composeKey(modelInfo.getProvider(), modelInfo.getName()), modelInfo);
        }
        for (ModelCapabilityProfile capabilityProfile : modelCapabilityApplicationService.listCapabilities(provider.name())) {
            String key = composeKey(provider.name(), capabilityProfile.getModel());
            resolvedCapabilities.put(key, capabilityProfile);
            modelsByKey.putIfAbsent(key, toModelInfo(capabilityProfile));
        }
        return new CatalogBuildResult(new ArrayList<>(modelsByKey.values()), Map.copyOf(resolvedCapabilities));
    }

    /**
     * 单 Provider 目录构建结果，避免已解析能力画像在合并模型时丢失。
     */
    private record CatalogBuildResult(
            List<ModelInfo> models,
            Map<String, ModelCapabilityProfile> capabilityProfiles) {
    }

    /**
     * 对单个目录范围执行能力校验；warn 只记录结果，strict 仅保留满足要求的模型。
     */
    private void appendCatalogScope(
            String scope,
            List<ModelInfo> scopeModels,
            Map<String, ModelCapabilityProfile> resolvedCapabilityProfiles,
            ModelCatalogQuery query,
            List<ModelInfo> selectedModels,
            Map<String, ModelCapabilityProfile> capabilityProfiles,
            Map<String, ModelCapabilityValidationResult> validationResults) {
        ModelCapabilityRequirement requirement = query.getCapabilityRequirement();
        ModelCapabilityValidationMode validationMode = modelCapabilityValidationService.resolveMode(query.getValidationMode());
        Map<String, List<ModelCapabilityViolation>> violationsByModel = new LinkedHashMap<>();
        int acceptedCount = 0;

        for (ModelInfo modelInfo : scopeModels) {
            ModelCapabilityProfile capabilityProfile = resolveCapabilityProfile(modelInfo, resolvedCapabilityProfiles);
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
     * 目录构建阶段已批量解析的能力画像优先复用，避免全量 `/api/models` 对几百个模型重复查库。
     */
    private ModelCapabilityProfile resolveCapabilityProfile(
            ModelInfo modelInfo,
            Map<String, ModelCapabilityProfile> resolvedCapabilityProfiles) {
        String key = composeKey(modelInfo.getProvider(), modelInfo.getName());
        if (resolvedCapabilityProfiles != null && resolvedCapabilityProfiles.containsKey(key)) {
            return resolvedCapabilityProfiles.get(key);
        }
        return modelCapabilityApplicationService.getCapability(modelInfo.getProvider(), modelInfo.getName());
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
                Map.of());
    }
}
