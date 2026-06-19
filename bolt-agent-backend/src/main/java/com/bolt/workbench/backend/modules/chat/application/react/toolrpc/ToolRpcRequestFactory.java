package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.jsonrpc.JsonRpcRequest;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcId;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcCodec;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolExecuteParams;
import org.springframework.stereotype.Component;

@Component
public class ToolRpcRequestFactory {

    public JsonRpcRequest createToolExecuteRequest(ToolRpcDispatchedCommand command) {
        return new JsonRpcRequest(
                JsonRpcCodec.VERSION,
                JsonRpcId.of(command.getCommandId()),
                ToolRpcMethods.TOOL_EXECUTE,
                ToolExecuteParams.builder()
                        .commandId(command.getCommandId())
                        .runId(command.getRunId())
                        .stepIndex(command.getStepIndex())
                        .toolCallId(command.getToolCallId())
                        .toolName(command.getToolName())
                        .arguments(command.getArguments())
                        .deadlineMs(command.getDeadlineMs())
                        .build());
    }
}
