package com.bolt.workbench.backend.modules.model.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ModelInfoDto {

    private String name;
    private String label;
    private String provider;
    private Integer maxTokenAllowed;
    private Integer maxCompletionTokens;
    private ModelCapabilityDto capability;
    private ModelCapabilityValidationDto validation;
}
