package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

@Component
public class InMemoryBrowserExecutorRegistry implements BrowserExecutorRegistry {

    private final ConcurrentMap<String, ConnectionRecord> connections = new ConcurrentHashMap<>();

    @Override
    public BrowserExecutorConnection register(String runId) {
        ConnectionRecord record = new ConnectionRecord(runId);
        ConnectionRecord previous = connections.put(runId, record);
        if (previous != null) {
            previous.close("replaced");
        }
        return record;
    }

    @Override
    public Optional<BrowserExecutorConnection> find(String runId) {
        return Optional.ofNullable(connections.get(runId));
    }

    @Override
    public ToolRpcDisconnectSubscription addDisconnectListener(String runId, Runnable listener) {
        ConnectionRecord record = connections.get(runId);
        if (record == null || listener == null) {
            return ToolRpcDisconnectSubscription.NOOP;
        }
        record.listeners.add(listener);
        return () -> record.listeners.remove(listener);
    }

    @Override
    public void unregister(String runId, String reason) {
        ConnectionRecord record = connections.remove(runId);
        if (record != null) {
            record.close(reason);
        }
    }

    private static class ConnectionRecord implements BrowserExecutorConnection {

        private final String runId;
        private final Sinks.Many<String> outbound = Sinks.many().unicast().onBackpressureBuffer();
        private final CopyOnWriteArrayList<Runnable> listeners = new CopyOnWriteArrayList<>();
        private volatile boolean closed;

        private ConnectionRecord(String runId) {
            this.runId = runId;
        }

        @Override
        public String getRunId() {
            return runId;
        }

        @Override
        public Flux<String> outboundMessages() {
            return outbound.asFlux();
        }

        @Override
        public boolean emit(String payload) {
            return !closed && outbound.tryEmitNext(payload).isSuccess();
        }

        private void close(String reason) {
            if (closed) {
                return;
            }
            closed = true;
            outbound.tryEmitComplete();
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
}
