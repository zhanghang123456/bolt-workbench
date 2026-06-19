package com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto;

import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolResultPayload {

    private String commandId;
    private String runId;
    private Integer stepIndex;
    private String toolCallId;
    private String toolName;
    private String status;
    private String summary;
    @Builder.Default
    private Map<String, Object> data = Map.of();
}
