package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.Optional;
import reactor.core.publisher.Flux;

public interface BrowserExecutorRegistry {

    BrowserExecutorConnection register(String runId);

    Optional<BrowserExecutorConnection> find(String runId);

    ToolRpcDisconnectSubscription addDisconnectListener(String runId, Runnable listener);

    void unregister(String runId, String reason);

    interface BrowserExecutorConnection {

        String getRunId();

        Flux<String> outboundMessages();

        boolean emit(String payload);
    }
}
