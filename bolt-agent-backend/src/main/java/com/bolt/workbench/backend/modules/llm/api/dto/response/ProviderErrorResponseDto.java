package com.bolt.workbench.backend.modules.llm.api.dto.response;

import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProviderErrorResponseDto {

    private boolean error;
    private String message;
    private int statusCode;
    private boolean isRetryable;
    private String provider;
    private CommonResponseMetadataDto metadata;
}
