package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ToolResultIngestResult {

    private ToolResultIngestStatus status;
    private String commandId;
    private String runId;
    private Integer stepIndex;
    private String toolCallId;
    private String toolName;
    private String reason;
    private AgentToolResultBatch completedBatch;

    public boolean isCompleted() {
        return status == ToolResultIngestStatus.COMPLETED;
    }
}
