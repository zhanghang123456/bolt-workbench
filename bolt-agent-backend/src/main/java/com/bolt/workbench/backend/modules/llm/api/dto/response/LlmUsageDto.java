package com.bolt.workbench.backend.modules.llm.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LlmUsageDto {

    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;
}
