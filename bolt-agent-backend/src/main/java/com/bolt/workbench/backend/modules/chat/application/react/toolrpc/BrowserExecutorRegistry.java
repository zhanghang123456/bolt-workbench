package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import reactor.core.publisher.Mono;

public interface BrowserExecutorRegistry {

    BrowserExecutorConnection register(String sessionId, ExecutorReadyParams params, Consumer<String> sender);

    Optional<BrowserExecutorConnection> findByRunId(String runId);

    Mono<BrowserExecutorConnection> awaitReady(String runId);

    ToolRpcDisconnectSubscription addDisconnectListener(String runId, Runnable listener);

    void heartbeat(String runId, String executorId, int sequence, Instant receivedAt);

    void unregisterSession(String sessionId, String reason);

    interface BrowserExecutorConnection {

        String getSessionId();

        String getRunId();

        String getExecutorId();

        List<String> getSupportedTools();

        Instant getConnectedAt();

        Instant getLastHeartbeatAt();

        boolean isReady();

        boolean supportsTool(String toolName);

        boolean emit(String payload);
    }
}
