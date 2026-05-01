package com.bolt.workbench.backend.modules.llm.api.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonIgnoreProperties(ignoreUnknown = true)
public class LlmRuntimeOptionsDto {

    private Double temperature;
    private Integer maxTokens;
    private Integer maxCompletionTokens;
    private Boolean toolChoiceNone;
    private Boolean reasoningModel;
}
