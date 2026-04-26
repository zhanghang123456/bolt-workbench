package com.bolt.workbench.backend.compatibility.dto.stream;

import java.time.Instant;

public class ToolResultEventDto extends StreamEventDto {

    private final String toolCallId;
    private final Object result;

    public ToolResultEventDto(String traceId, Instant timestamp, String toolCallId, Object result) {
        super("tool-result", traceId, timestamp);
        this.toolCallId = toolCallId;
        this.result = result;
    }

    public String getToolCallId() {
        return toolCallId;
    }

    public Object getResult() {
        return result;
    }
}
