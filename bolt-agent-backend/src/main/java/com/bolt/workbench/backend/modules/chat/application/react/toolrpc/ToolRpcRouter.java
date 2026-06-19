package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcCodec;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcErrorResponse;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcInboundMessage;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcNotification;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcOutboundMessage;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcRequest;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcSuccessResponse;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorHeartbeatParams;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyParams;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ExecutorReadyResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.dto.ToolProgressParams;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketSession;

@Component
@RequiredArgsConstructor
public class ToolRpcRouter {

    public static final String SESSION_SENDER_ATTRIBUTE = ToolRpcRouter.class.getName() + ".sender";
    public static final String SESSION_RUN_ID_ATTRIBUTE = ToolRpcRouter.class.getName() + ".runId";

    private final JsonRpcCodec jsonRpcCodec;
    private final ToolRpcBusinessValidator toolRpcBusinessValidator;
    private final ExecutorReadyHandler executorReadyHandler;
    private final ExecutorHeartbeatHandler executorHeartbeatHandler;
    private final ToolProgressBuffer toolProgressBuffer;
    private final ToolRpcResponseMapper toolRpcResponseMapper;
    private final ToolResultIngestor toolResultIngestor;

    public List<JsonRpcOutboundMessage> handle(WebSocketSession session, JsonRpcInboundMessage message) {
        if (message instanceof JsonRpcRequest request) {
            return List.of(handleRequest(session, request));
        }
        if (message instanceof JsonRpcNotification notification) {
            handleNotification(notification);
            return List.of();
        }
        if (message instanceof JsonRpcSuccessResponse response) {
            toolResultIngestor.ingest(toolRpcResponseMapper.fromSuccess(response));
            return List.of();
        }
        if (message instanceof JsonRpcErrorResponse response) {
            toolResultIngestor.ingest(toolRpcResponseMapper.fromError(response));
            return List.of();
        }
        throw new InvalidRequestException("Unsupported Tool RPC message type");
    }

    private JsonRpcOutboundMessage handleRequest(WebSocketSession session, JsonRpcRequest request) {
        try {
            if (ToolRpcMethods.EXECUTOR_READY.equals(request.method())) {
                ExecutorReadyParams params = toolRpcBusinessValidator.validateExecutorReady(request.params());
                ExecutorReadyResult result = executorReadyHandler.handle(session, params);
                return new JsonRpcSuccessResponse(JsonRpcCodec.VERSION, request.id(), result);
            }
            return jsonRpcCodec.methodNotFoundResponse(request.id(), "Unknown Tool RPC method: " + request.method());
        } catch (InvalidRequestException ex) {
            return jsonRpcCodec.invalidParamsResponse(request.id(), ex.getMessage(), null);
        } catch (RuntimeException ex) {
            return jsonRpcCodec.errorResponse(request.id(), -32603, "Internal error", null);
        }
    }

    private void handleNotification(JsonRpcNotification notification) {
        if (ToolRpcMethods.EXECUTOR_HEARTBEAT.equals(notification.method())) {
            ExecutorHeartbeatParams params = toolRpcBusinessValidator.validateExecutorHeartbeat(notification.params());
            executorHeartbeatHandler.handle(params);
            return;
        }
        if (ToolRpcMethods.TOOL_PROGRESS.equals(notification.method())) {
            ToolProgressParams params = toolRpcBusinessValidator.validateToolProgress(notification.params());
            toolProgressBuffer.append(params);
            return;
        }
        throw new InvalidRequestException("Unknown Tool RPC method: " + notification.method());
    }
}
