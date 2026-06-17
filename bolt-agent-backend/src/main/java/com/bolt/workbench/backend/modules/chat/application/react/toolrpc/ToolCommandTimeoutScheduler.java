package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

public interface ToolCommandTimeoutScheduler {

    void schedule(ToolRpcDispatchedCommand command, Runnable callback);

    void cancel(String commandId);
}
