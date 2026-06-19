package com.bolt.workbench.backend.modules.chat.api.toolrpc;

import com.bolt.workbench.backend.common.jsonrpc.JsonRpcCodec;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcErrorCodes;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcOutboundMessage;
import com.bolt.workbench.backend.common.jsonrpc.JsonRpcProtocolException;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.BrowserExecutorRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcRouter;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.CloseStatus;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

@Component
@RequiredArgsConstructor
@Slf4j
public class ToolRpcWebSocketGateway implements WebSocketHandler {

    private final BrowserExecutorRegistry browserExecutorRegistry;
    private final JsonRpcCodec jsonRpcCodec;
    private final ToolRpcRouter toolRpcRouter;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        Sinks.Many<String> outbound = Sinks.many().unicast().onBackpressureBuffer();
        Consumer<String> sender = payload -> emitOutbound(outbound, payload);
        Map<String, Object> attributes = session.getAttributes();
        attributes.put(ToolRpcRouter.SESSION_SENDER_ATTRIBUTE, sender);
        Mono<Void> outboundStream = session.send(outbound.asFlux().map(session::textMessage));
        Mono<Void> inbound = session.receive()
                .map(message -> message.getPayloadAsText())
                .doOnNext(payload -> handleInbound(session, outbound, payload))
                .doFinally(signalType -> {
                    String runId = attribute(attributes, ToolRpcRouter.SESSION_RUN_ID_ATTRIBUTE);
                    log.warn("executor.disconnected runId={} sessionId={} reason={}", runId, session.getId(), signalType.name());
                    browserExecutorRegistry.unregisterSession(session.getId(), signalType.name());
                    attributes.remove(ToolRpcRouter.SESSION_SENDER_ATTRIBUTE);
                    attributes.remove(ToolRpcRouter.SESSION_RUN_ID_ATTRIBUTE);
                    outbound.tryEmitComplete();
                })
                .then();
        return outboundStream.and(inbound);
    }

    private void handleInbound(WebSocketSession session, Sinks.Many<String> outbound, String payload) {
        try {
            List<JsonRpcOutboundMessage> responses = toolRpcRouter.handle(session, jsonRpcCodec.decode(payload));
            for (JsonRpcOutboundMessage response : responses) {
                emitOutbound(outbound, jsonRpcCodec.encode(response));
            }
        } catch (JsonRpcProtocolException ex) {
            if (ex.getCode() == JsonRpcErrorCodes.PARSE_ERROR) {
                emitOutbound(outbound, jsonRpcCodec.encode(jsonRpcCodec.parseErrorResponse()));
                return;
            }
            emitOutbound(outbound, jsonRpcCodec.encode(jsonRpcCodec.invalidRequestResponse(null, ex.getMessage())));
        } catch (RuntimeException ex) {
            log.warn("tool.rpc.protocol_error sessionId={} message={}", session.getId(), ex.getMessage());
            browserExecutorRegistry.unregisterSession(session.getId(), ex.getMessage());
            session.close(CloseStatus.PROTOCOL_ERROR).subscribe();
        }
    }

    private void emitOutbound(Sinks.Many<String> outbound, String payload) {
        if (payload == null) {
            return;
        }
        Sinks.EmitResult result = outbound.tryEmitNext(payload);
        if (result.isFailure()) {
            throw new IllegalStateException("Failed to emit Tool RPC outbound message: " + result.name());
        }
    }

    private String attribute(Map<String, Object> attributes, String key) {
        Object value = attributes == null ? null : attributes.get(key);
        return value == null ? null : String.valueOf(value);
    }
}
