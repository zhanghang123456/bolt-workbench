package com.bolt.workbench.backend.modules.model.api.mapper;

import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelInfoDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.api.dto.response.ProviderInfoDto;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderSetting;

import java.util.List;

/**
 * API mapper for model module DTOs.
 */
public final class ModelApiMapper {

    private ModelApiMapper() {
    }

    public static ModelInfoDto toModelInfoDto(ModelInfo modelInfo) {
        if (modelInfo == null) {
            return null;
        }
        return new ModelInfoDto(
                modelInfo.getName(),
                modelInfo.getLabel(),
                modelInfo.getProvider(),
                modelInfo.getMaxTokenAllowed(),
                modelInfo.getMaxCompletionTokens());
    }

    public static List<ModelInfoDto> toModelInfoDtos(List<ModelInfo> modelInfos) {
        if (modelInfos == null) {
            return List.of();
        }
        return modelInfos.stream()
                .map(ModelApiMapper::toModelInfoDto)
                .toList();
    }

    public static ProviderInfoDto toProviderInfoDto(ProviderInfo providerInfo) {
        if (providerInfo == null) {
            return null;
        }
        return new ProviderInfoDto(
                providerInfo.getName(),
                toModelInfoDtos(providerInfo.getStaticModels()),
                providerInfo.getApiKeyLink(),
                providerInfo.getLabelForGetApiKey(),
                providerInfo.getIcon());
    }

    public static List<ProviderInfoDto> toProviderInfoDtos(List<ProviderInfo> providerInfos) {
        if (providerInfos == null) {
            return List.of();
        }
        return providerInfos.stream()
                .map(ModelApiMapper::toProviderInfoDto)
                .toList();
    }

    public static ModelsResponseDto toModelsResponseDto(ModelListResult result) {
        if (result == null) {
            return new ModelsResponseDto(List.of(), List.of(), null);
        }
        return new ModelsResponseDto(
                toModelInfoDtos(result.getModelList()),
                toProviderInfoDtos(result.getProviders()),
                toProviderInfoDto(result.getDefaultProvider()));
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
}
