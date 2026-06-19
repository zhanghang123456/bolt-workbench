package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import lombok.Getter;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

@Component
public class InMemoryBrowserExecutorRegistry implements BrowserExecutorRegistry {

    private final ConcurrentMap<String, ConnectionRecord> connectionsByRunId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, ConnectionRecord> connectionsBySessionId = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, CopyOnWriteArrayList<Sinks.One<BrowserExecutorConnection>>> waitersByRunId =
            new ConcurrentHashMap<>();

    @Override
    public BrowserExecutorConnection register(String sessionId, ExecutorReadyParams params, Consumer<String> sender) {
        Instant connectedAt = Instant.now();
        ConnectionRecord record = new ConnectionRecord(
                sessionId,
                params.getRunId(),
                params.getExecutorId(),
                params.getSupportedTools(),
                connectedAt,
                sender);
        ConnectionRecord previous = connectionsByRunId.put(params.getRunId(), record);
        if (previous != null) {
            previous.close("replaced");
            connectionsBySessionId.remove(previous.getSessionId(), previous);
        }
        ConnectionRecord previousSession = connectionsBySessionId.put(sessionId, record);
        if (previousSession != null && previousSession != previous) {
            connectionsByRunId.remove(previousSession.getRunId(), previousSession);
            previousSession.close("replaced_session");
        }
        notifyWaiters(params.getRunId(), record);
        return record;
    }

    @Override
    public Optional<BrowserExecutorConnection> findByRunId(String runId) {
        return Optional.ofNullable(connectionsByRunId.get(runId));
    }

    @Override
    public Mono<BrowserExecutorConnection> awaitReady(String runId) {
        if (runId == null || runId.isBlank()) {
            return Mono.error(new InvalidRequestException("Tool RPC runId is required"));
        }

        ConnectionRecord existing = connectionsByRunId.get(runId);
        if (existing != null) {
            return Mono.just(existing);
        }

        return Mono.defer(() -> {
            ConnectionRecord latest = connectionsByRunId.get(runId);
            if (latest != null) {
                return Mono.just(latest);
            }

            Sinks.One<BrowserExecutorConnection> waiter = Sinks.one();
            waitersByRunId.compute(runId, (ignored, current) -> {
                CopyOnWriteArrayList<Sinks.One<BrowserExecutorConnection>> next =
                        current == null ? new CopyOnWriteArrayList<>() : current;
                next.add(waiter);
                return next;
            });

            ConnectionRecord afterRegister = connectionsByRunId.get(runId);
            if (afterRegister != null) {
                waiter.tryEmitValue(afterRegister);
            }

            return waiter.asMono().doFinally(signalType -> removeWaiter(runId, waiter));
        });
    }

    @Override
    public ToolRpcDisconnectSubscription addDisconnectListener(String runId, Runnable listener) {
        ConnectionRecord record = connectionsByRunId.get(runId);
        if (record == null || listener == null) {
            return ToolRpcDisconnectSubscription.NOOP;
        }
        record.listeners.add(listener);
        return () -> record.listeners.remove(listener);
    }

    @Override
    public void heartbeat(String runId, String executorId, int sequence, Instant receivedAt) {
        ConnectionRecord record = connectionsByRunId.get(runId);
        if (record == null) {
            throw new InvalidRequestException("Tool RPC executor is not registered");
        }
        if (!record.getExecutorId().equals(executorId)) {
            throw new InvalidRequestException("Tool RPC executorId does not match registered connection");
        }
        record.touchHeartbeat(receivedAt == null ? Instant.now() : receivedAt);
    }

    @Override
    public void unregisterSession(String sessionId, String reason) {
        ConnectionRecord record = connectionsBySessionId.remove(sessionId);
        if (record != null) {
            connectionsByRunId.remove(record.getRunId(), record);
            record.close(reason);
        }
    }

    @Getter
    private static class ConnectionRecord implements BrowserExecutorConnection {

        private final String sessionId;
        private final String runId;
        private final String executorId;
        private final List<String> supportedTools;
        private final Instant connectedAt;
        private final Consumer<String> sender;
        private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
        private volatile Instant lastHeartbeatAt;
        private volatile boolean closed;

        private ConnectionRecord(
                String sessionId,
                String runId,
                String executorId,
                List<String> supportedTools,
                Instant connectedAt,
                Consumer<String> sender) {
            this.sessionId = sessionId;
            this.runId = runId;
            this.executorId = executorId;
            this.supportedTools = supportedTools == null ? List.of() : List.copyOf(supportedTools);
            this.connectedAt = connectedAt;
            this.lastHeartbeatAt = connectedAt;
            this.sender = sender;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public boolean supportsTool(String toolName) {
            return toolName != null && supportedTools.contains(toolName);
        }

        @Override
        public boolean emit(String payload) {
            if (closed || payload == null || sender == null) {
                return false;
            }
            try {
                sender.accept(payload);
                return true;
            } catch (RuntimeException ex) {
                return false;
            }
        }

        private void touchHeartbeat(Instant receivedAt) {
            lastHeartbeatAt = receivedAt == null ? Instant.now() : receivedAt;
        }

        private void close(String reason) {
            if (closed) {
                return;
            }
            closed = true;
            for (Runnable listener : listeners) {
                try {
                    listener.run();
                } catch (RuntimeException ignored) {
                    // Listener failures should not block registry cleanup.
                }
            }
            listeners.clear();
        }
    }

    private void notifyWaiters(String runId, ConnectionRecord record) {
        if (runId == null || record == null) {
            return;
        }
        List<Sinks.One<BrowserExecutorConnection>> waiters = waitersByRunId.remove(runId);
        if (waiters == null) {
            return;
        }
        for (Sinks.One<BrowserExecutorConnection> waiter : waiters) {
            waiter.tryEmitValue(record);
        }
    }

    private void removeWaiter(String runId, Sinks.One<BrowserExecutorConnection> waiter) {
        if (runId == null || waiter == null) {
            return;
        }
        waitersByRunId.computeIfPresent(runId, (ignored, waiters) -> {
            waiters.remove(waiter);
            return waiters.isEmpty() ? null : waiters;
        });
    }
}
