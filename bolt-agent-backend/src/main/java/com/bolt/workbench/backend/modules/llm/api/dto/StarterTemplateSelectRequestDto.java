package com.bolt.workbench.backend.modules.llm.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * starter template 新接口只接收共享契约要求的 message/model/provider 字段。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class StarterTemplateSelectRequestDto {

    @NotBlank
    private String message;
    private String model;
    @Valid
    private LlmProviderDto provider;
}
