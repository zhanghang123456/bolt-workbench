package com.bolt.workbench.backend.modules.llm.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * prompt enhancement 新接口只暴露 prompt/model/provider，彻底切断 legacy 凭证输入。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class PromptEnhanceRequestDto {

    @NotBlank
    private String prompt;
    private String model;
    @Valid
    private LlmProviderDto provider;
}
