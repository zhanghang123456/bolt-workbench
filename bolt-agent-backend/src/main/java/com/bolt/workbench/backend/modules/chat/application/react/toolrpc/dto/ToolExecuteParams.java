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
public class ToolExecuteParams {

    private String commandId;
    private String runId;
    private Integer stepIndex;
    private String toolCallId;
    private String toolName;
    @Builder.Default
    private Map<String, Object> arguments = Map.of();
    private Long deadlineMs;
}
