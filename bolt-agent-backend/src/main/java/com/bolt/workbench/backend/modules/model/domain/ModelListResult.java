package com.bolt.workbench.backend.modules.model.domain;

import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

@Data
@NoArgsConstructor
public class ModelListResult {

    private List<ModelInfo> modelList;
    private List<ProviderInfo> providers;
    private ProviderInfo defaultProvider;
    private Map<String, ModelCapabilityProfile> capabilityProfiles;
    private Map<String, ModelCapabilityValidationResult> validationResults;
    private Map<String, ModelDiscoveryResult> discoveryResults;

    /**
     * 保持旧链路仍可使用三参构造，新增能力字段默认按空映射处理。
     */
    public ModelListResult(List<ModelInfo> modelList, List<ProviderInfo> providers, ProviderInfo defaultProvider) {
        this(modelList, providers, defaultProvider, Map.of(), Map.of(), Map.of());
    }

    /**
     * 目录结果同时携带能力画像与校验结果，供 API mapper 做 additive 输出。
     */
    public ModelListResult(
            List<ModelInfo> modelList,
            List<ProviderInfo> providers,
            ProviderInfo defaultProvider,
            Map<String, ModelCapabilityProfile> capabilityProfiles,
            Map<String, ModelCapabilityValidationResult> validationResults) {
        this(modelList, providers, defaultProvider, capabilityProfiles, validationResults, Map.of());
    }

    /**
     * 目录结果同时携带 Provider 发现状态，供 API mapper 做 additive 输出。
     */
    public ModelListResult(
            List<ModelInfo> modelList,
            List<ProviderInfo> providers,
            ProviderInfo defaultProvider,
            Map<String, ModelCapabilityProfile> capabilityProfiles,
            Map<String, ModelCapabilityValidationResult> validationResults,
            Map<String, ModelDiscoveryResult> discoveryResults) {
        this.modelList = modelList;
        this.providers = providers;
        this.defaultProvider = defaultProvider;
        this.capabilityProfiles = capabilityProfiles;
        this.validationResults = validationResults;
        this.discoveryResults = discoveryResults;
    }

    /**
     * 用 provider+model 复合键定位能力画像，避免 mapper 重复拼 key 逻辑。
     */
    public ModelCapabilityProfile findCapabilityProfile(ModelInfo modelInfo) {
        return modelInfo == null || capabilityProfiles == null ? null : capabilityProfiles.get(composeKey(modelInfo));
    }

    /**
     * 统一暴露单模型的校验结果查询入口，保持 DTO 映射层无状态。
     */
    public ModelCapabilityValidationResult findValidationResult(ModelInfo modelInfo) {
        return modelInfo == null || validationResults == null ? null : validationResults.get(composeKey(modelInfo));
    }

    /**
     * 统一暴露 Provider 动态发现状态。
     */
    public ModelDiscoveryResult findDiscoveryResult(String provider) {
        return provider == null || discoveryResults == null ? null : discoveryResults.get(provider);
    }

    /**
     * 固定目录结果的能力索引键格式，确保应用层与 mapper 层一致。
     */
    private String composeKey(ModelInfo modelInfo) {
        return modelInfo.getProvider() + ":" + modelInfo.getName();
    }
}
