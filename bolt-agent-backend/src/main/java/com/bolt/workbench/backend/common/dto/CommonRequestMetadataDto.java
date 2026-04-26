package com.bolt.workbench.backend.common.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CommonRequestMetadataDto {

    private String traceId;
    private String requestId;
    private String clientVersion;
    private String workspaceId;
    private String conversationId;
    private Map<String, Object> extensions;
}
