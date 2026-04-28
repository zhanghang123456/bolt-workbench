package com.bolt.workbench.backend.modules.model.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProviderInfoDto {

    private String name;
    private List<ModelInfoDto> staticModels;

    @JsonProperty("getApiKeyLink")
    private String apiKeyLink;

    private String labelForGetApiKey;
    private String icon;
}
