package com.bolt.workbench.backend.modules.llm.api.dto.response;

import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LlmCallResponseDto {

    /**
     * 顶层 text 是 legacy caller 的强兼容字段，不能丢。
     */
    private String text;
    private String finishReason;
    private LlmUsageDto usage;
    private Map<String, Object> providerMetadata;
    private CommonResponseMetadataDto metadata;
}
