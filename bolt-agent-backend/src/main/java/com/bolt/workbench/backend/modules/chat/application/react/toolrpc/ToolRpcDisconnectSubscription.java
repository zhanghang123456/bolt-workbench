package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

@FunctionalInterface
public interface ToolRpcDisconnectSubscription extends AutoCloseable {

    ToolRpcDisconnectSubscription NOOP = () -> {
    };

    @Override
    void close();
}
