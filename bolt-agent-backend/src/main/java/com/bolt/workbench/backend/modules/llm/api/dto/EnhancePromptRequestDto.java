package com.bolt.workbench.backend.modules.llm.api.dto;

import com.bolt.workbench.backend.common.dto.CommonRequestMetadataDto;
import com.bolt.workbench.backend.common.dto.ModelSelectionDto;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class EnhancePromptRequestDto {

    private String message;
    private String model;
    private LlmProviderDto provider;
    private Map<String, String> apiKeys;
    private ModelSelectionDto modelSelection;
    private ProviderConfigRefDto providerConfig;
    private CommonRequestMetadataDto metadata;
    private LlmRuntimeOptionsDto options;
}
