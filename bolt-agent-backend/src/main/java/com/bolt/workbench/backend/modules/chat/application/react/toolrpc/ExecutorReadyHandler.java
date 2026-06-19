package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyResult;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketSession;

@Component
@RequiredArgsConstructor
@Slf4j
public class ExecutorReadyHandler {

    public static final int TOOL_RPC_PROTOCOL_VERSION = 1;
    public static final int SERVER_HEARTBEAT_TIMEOUT_MS = 45_000;

    private final BrowserExecutorRegistry browserExecutorRegistry;

    public ExecutorReadyResult handle(WebSocketSession session, ExecutorReadyParams params) {
        Consumer<String> sender = sessionSender(session);
        BrowserExecutorRegistry.BrowserExecutorConnection connection = browserExecutorRegistry.register(
                session.getId(),
                params,
                sender);
        session.getAttributes().put(ToolRpcRouter.SESSION_RUN_ID_ATTRIBUTE, params.getRunId());
        log.info(
                "executor.ready runId={} sessionId={} executorId={} supportedTools={}",
                params.getRunId(),
                session.getId(),
                params.getExecutorId(),
                params.getSupportedTools());
        return ExecutorReadyResult.builder()
                .status("ready")
                .protocolVersion(TOOL_RPC_PROTOCOL_VERSION)
                .runId(connection.getRunId())
                .executorId(connection.getExecutorId())
                .serverHeartbeatTimeoutMs(SERVER_HEARTBEAT_TIMEOUT_MS)
                .registeredAt(connection.getConnectedAt().toString())
                .build();
    }

    @SuppressWarnings("unchecked")
    private Consumer<String> sessionSender(WebSocketSession session) {
        Map<String, Object> attributes = session == null ? null : session.getAttributes();
        Object sender = attributes == null ? null : attributes.get(ToolRpcRouter.SESSION_SENDER_ATTRIBUTE);
        if (sender instanceof Consumer<?> consumer) {
            return (Consumer<String>) consumer;
        }
        throw new InvalidRequestException("Tool RPC session sender is unavailable");
    }
}
