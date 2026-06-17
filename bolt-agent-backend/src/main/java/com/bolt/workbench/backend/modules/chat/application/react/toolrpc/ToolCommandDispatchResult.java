package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.List;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class ToolCommandDispatchResult {

    @Builder.Default
    private List<ToolRpcDispatchedCommand> allCommands = List.of();
    @Builder.Default
    private List<ToolRpcDispatchedCommand> websocketCommands = List.of();
    @Builder.Default
    private List<ToolRpcFinalCommand> immediateFinalCommands = List.of();
    @Builder.Default
    private ToolRpcDisconnectSubscription disconnectSubscription = ToolRpcDisconnectSubscription.NOOP;

    public boolean hasWebSocketCommands() {
        return websocketCommands != null && !websocketCommands.isEmpty();
    }
}
