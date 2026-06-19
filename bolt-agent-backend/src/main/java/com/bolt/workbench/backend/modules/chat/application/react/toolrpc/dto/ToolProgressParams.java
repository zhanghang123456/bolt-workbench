package com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ToolProgressParams {

    private String commandId;
    private String runId;
    private Integer stepIndex;
    private String toolCallId;
    private String toolName;
    private String stream;
    private Integer sequence;
    private String delta;
}
