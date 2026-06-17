package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.Map;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ToolRpcDispatchedCommand {

    private String commandId;
    private String runId;
    private int stepIndex;
    private String toolCallId;
    private String toolName;
    private Map<String, Object> arguments;
    private long deadlineMs;
    private int attempt;

    public ToolRpcMessages.ExecuteRequest toRequest() {
        return new ToolRpcMessages.ExecuteRequest(
                ToolRpcMessages.JSONRPC_VERSION,
                commandId,
                ToolRpcMessages.METHOD_TOOL_EXECUTE,
                new ToolRpcMessages.ExecuteParams(
                        commandId,
                        runId,
                        stepIndex,
                        toolCallId,
                        toolName,
                        arguments,
                        deadlineMs));
    }
}
