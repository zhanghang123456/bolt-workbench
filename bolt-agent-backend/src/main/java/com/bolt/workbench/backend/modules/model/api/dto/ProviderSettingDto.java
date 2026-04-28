package com.bolt.workbench.backend.modules.model.api.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class ProviderSettingDto {

    private Boolean enabled;
    private String baseUrl;

    @JsonProperty("openAiLikeApiModels")
    @JsonAlias("OPENAI_LIKE_API_MODELS")
    private String openAiLikeApiModels;
}
