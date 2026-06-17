package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ToolRpcFinalCommand {

    public enum Source {
        ACTUAL,
        SYNTHETIC,
        TIMED_OUT
    }

    private String commandId;
    private String runId;
    private int stepIndex;
    private String toolCallId;
    private String toolName;
    private AgentToolResultItem toolResult;
    private Source source;

    public boolean isTimedOut() {
        return source == Source.TIMED_OUT;
    }
}
