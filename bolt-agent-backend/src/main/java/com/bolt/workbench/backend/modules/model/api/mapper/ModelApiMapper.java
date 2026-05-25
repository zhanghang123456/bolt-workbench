package com.bolt.workbench.backend.modules.model.api.mapper;

import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelCapabilityDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelCapabilityIssueDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelCapabilityValidationDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelInfoDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ProviderDiscoveryStatusDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ProviderInfoDto;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityViolation;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityWarning;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderSetting;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;

import java.util.List;

/**
 * API mapper for model module DTOs.
 */
public final class ModelApiMapper {

    private ModelApiMapper() {
    }

    /**
     * 在兼容旧字段的同时追加能力与校验信息，保持 `/api/models` 响应只增不减。
     */
    public static ModelInfoDto toModelInfoDto(ModelInfo modelInfo, ModelListResult result) {
        if (modelInfo == null) {
            return null;
        }
        ModelCapabilityProfile capabilityProfile = result == null ? null : result.findCapabilityProfile(modelInfo);
        ModelCapabilityValidationResult validationResult = result == null ? null : result.findValidationResult(modelInfo);
        return new ModelInfoDto(
                modelInfo.getName(),
                modelInfo.getLabel(),
                modelInfo.getProvider(),
                modelInfo.getMaxTokenAllowed(),
                modelInfo.getMaxCompletionTokens(),
                toModelCapabilityDto(capabilityProfile),
                toModelCapabilityValidationDto(validationResult));
    }

    /**
     * 批量映射模型列表，并通过目录结果补齐能力画像。
     */
    public static List<ModelInfoDto> toModelInfoDtos(List<ModelInfo> modelInfos, ModelListResult result) {
        if (modelInfos == null) {
            return List.of();
        }
        return modelInfos.stream()
                .map(modelInfo -> toModelInfoDto(modelInfo, result))
                .toList();
    }

    /**
     * provider DTO 继续保留原结构，但其静态模型项可附带新的能力信息。
     */
    public static ProviderInfoDto toProviderInfoDto(ProviderInfo providerInfo, ModelListResult result) {
        if (providerInfo == null) {
            return null;
        }
        ModelDiscoveryResult discoveryResult = result == null ? null : result.findDiscoveryResult(providerInfo.getName());
        return new ProviderInfoDto(
                providerInfo.getName(),
                toModelInfoDtos(providerInfo.getStaticModels(), result),
                providerInfo.getApiKeyLink(),
                providerInfo.getLabelForGetApiKey(),
                providerInfo.getIcon(),
                providerInfo.getEnabled(),
                providerInfo.getImplemented(),
                providerInfo.getSupportsDynamicModels(),
                providerInfo.getModelDiscoveryMode() == null && discoveryResult != null
                        ? discoveryResult.getMode()
                        : providerInfo.getModelDiscoveryMode(),
                providerInfo.getCredentialOptional(),
                providerInfo.getOpenAiCompatible(),
                providerInfo.getLocalRuntime());
    }

    /**
     * 统一映射 provider 列表，避免 provider 视图与 modelList 视图能力字段不一致。
     */
    public static List<ProviderInfoDto> toProviderInfoDtos(List<ProviderInfo> providerInfos, ModelListResult result) {
        if (providerInfos == null) {
            return List.of();
        }
        return providerInfos.stream()
                .map(providerInfo -> toProviderInfoDto(providerInfo, result))
                .toList();
    }

    /**
     * 保持顶层仍以 `modelList/providers/defaultProvider` 输出，只把能力信息作为附加字段扩展。
     */
    public static ModelsResponseDto toModelsResponseDto(ModelListResult result) {
        if (result == null) {
            return new ModelsResponseDto(List.of(), List.of(), null, List.of());
        }
        return new ModelsResponseDto(
                toModelInfoDtos(result.getModelList(), result),
                toProviderInfoDtos(result.getProviders(), result),
                toProviderInfoDto(result.getDefaultProvider(), result),
                toProviderDiscoveryStatusDtos(result));
    }

    private static List<ProviderDiscoveryStatusDto> toProviderDiscoveryStatusDtos(ModelListResult result) {
        if (result == null || result.getProviders() == null) {
            return List.of();
        }
        return result.getProviders().stream()
                .map(providerInfo -> {
                    ModelDiscoveryResult discoveryResult = result.findDiscoveryResult(providerInfo.getName());
                    return new ProviderDiscoveryStatusDto(
                            providerInfo.getName(),
                            providerInfo.getImplemented() == null || Boolean.TRUE.equals(providerInfo.getImplemented()),
                            discoveryResult != null && discoveryResult.isAttempted(),
                            discoveryResult != null && discoveryResult.isSucceeded(),
                            discoveryResult == null ? providerInfo.getModelDiscoveryMode() : discoveryResult.getMode(),
                            discoveryResult == null ? null : discoveryResult.getFailureCode(),
                            discoveryResult == null ? null : discoveryResult.getSource());
                })
                .toList();
    }

    public static ProviderSetting toProviderSetting(ProviderSettingDto providerSettingDto) {
        if (providerSettingDto == null) {
            return null;
        }
        return new ProviderSetting(
                providerSettingDto.getEnabled(),
                providerSettingDto.getBaseUrl(),
                providerSettingDto.getOpenAiLikeApiModels());
    }

    public static ProviderSettingDto toProviderSettingDto(ProviderSetting providerSetting) {
        if (providerSetting == null) {
            return null;
        }
        return new ProviderSettingDto(
                providerSetting.getEnabled(),
                providerSetting.getBaseUrl(),
                providerSetting.getOpenAiLikeApiModels());
    }

    /**
     * 把领域能力画像映射成对外 DTO，字段名直接对齐阶段契约定义。
     */
    private static ModelCapabilityDto toModelCapabilityDto(ModelCapabilityProfile capabilityProfile) {
        if (capabilityProfile == null) {
            return null;
        }
        return new ModelCapabilityDto(
                capabilityProfile.getStreaming(),
                capabilityProfile.getToolCalling(),
                capabilityProfile.getStrictToolCalling(),
                capabilityProfile.getToolCallStreaming(),
                capabilityProfile.getJsonSchemaResponse(),
                capabilityProfile.getStructuredOutput(),
                capabilityProfile.getJsonMode(),
                capabilityProfile.getVision(),
                capabilityProfile.getImageInput(),
                capabilityProfile.getImageOutput(),
                capabilityProfile.getReasoning(),
                capabilityProfile.getEmbeddings(),
                capabilityProfile.getRerank(),
                capabilityProfile.getContextWindow(),
                capabilityProfile.getMaxOutputTokens(),
                capabilityProfile.getCodingCapability() == null ? null : capabilityProfile.getCodingCapability().isRecommended(),
                capabilityProfile.getLifecycleStatus(),
                capabilityProfile.getCapabilityConfidence(),
                capabilityProfile.getCapabilitySource());
    }

    /**
     * 仅在当前模型存在 warning 或 violation 时输出 validation 字段，避免空字段噪音。
     */
    private static ModelCapabilityValidationDto toModelCapabilityValidationDto(ModelCapabilityValidationResult validationResult) {
        if (validationResult == null || (!validationResult.hasWarnings() && !validationResult.hasViolations())) {
            return null;
        }
        return new ModelCapabilityValidationDto(
                toWarningIssueDtos(validationResult.getWarnings()),
                toViolationIssueDtos(validationResult.getViolations()));
    }

    /**
     * warning 与 violation 共用同一 DTO 结构，便于前端统一渲染提示列表。
     */
    private static List<ModelCapabilityIssueDto> toWarningIssueDtos(List<ModelCapabilityWarning> warnings) {
        if (warnings == null) {
            return List.of();
        }
        return warnings.stream()
                .map(warning -> new ModelCapabilityIssueDto(
                        warning.getCode(),
                        warning.getFieldName(),
                        warning.getMessage(),
                        warning.getRequiredValue(),
                        warning.getActualValue()))
                .toList();
    }

    /**
     * violation 继续保留 required/actual 细节，供 strict 失败时做精准定位。
     */
    private static List<ModelCapabilityIssueDto> toViolationIssueDtos(List<ModelCapabilityViolation> violations) {
        if (violations == null) {
            return List.of();
        }
        return violations.stream()
                .map(violation -> new ModelCapabilityIssueDto(
                        violation.getCode(),
                        violation.getFieldName(),
                        violation.getMessage(),
                        violation.getRequiredValue(),
                        violation.getActualValue()))
                .toList();
    }
}
