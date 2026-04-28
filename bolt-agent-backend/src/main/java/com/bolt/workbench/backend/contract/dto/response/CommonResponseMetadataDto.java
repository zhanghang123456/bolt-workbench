package com.bolt.workbench.backend.contract.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommonResponseMetadataDto {

    private String traceId;
    private String requestId;
    private Map<String, Object> extensions;
}
