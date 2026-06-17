package com.bolt.workbench.backend.modules.chat.api.toolrpc;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.BrowserExecutorRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolProgressBuffer;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestor;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcMessageCodec;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcMessages;
import java.net.URI;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.socket.WebSocketHandler;
import org.springframework.web.reactive.socket.WebSocketSession;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
@Slf4j
public class ToolRpcWebSocketGateway implements WebSocketHandler {

    private final BrowserExecutorRegistry browserExecutorRegistry;
    private final ToolRpcMessageCodec toolRpcMessageCodec;
    private final ToolResultIngestor toolResultIngestor;
    private final ToolProgressBuffer toolProgressBuffer;

    @Override
    public Mono<Void> handle(WebSocketSession session) {
        String runId = extractRunId(session.getHandshakeInfo().getUri());
        log.info("executor.ready runId={} sessionId={}", runId, session.getId());
        BrowserExecutorRegistry.BrowserExecutorConnection connection = browserExecutorRegistry.register(runId);
        Mono<Void> outbound = session.send(connection.outboundMessages().map(session::textMessage));
        Mono<Void> inbound = session.receive()
                .map(message -> message.getPayloadAsText())
                .doOnNext(this::handleInbound)
                .doFinally(signalType -> {
                    log.warn("executor.disconnected runId={} sessionId={} reason={}", runId, session.getId(), signalType.name());
                    browserExecutorRegistry.unregister(runId, signalType.name());
                })
                .then();
        return outbound.and(inbound);
    }

    private void handleInbound(String payload) {
        ToolRpcMessages.InboundMessage inboundMessage = toolRpcMessageCodec.decodeInbound(payload);
        if (inboundMessage instanceof ToolRpcMessages.ProgressNotification progressNotification) {
            toolProgressBuffer.append(progressNotification);
            return;
        }
        if (inboundMessage instanceof ToolRpcMessages.FinalMessage finalMessage) {
            toolResultIngestor.ingest(finalMessage);
        }
    }

    private String extractRunId(URI uri) {
        String runId = UriComponentsBuilder.fromUri(uri).build().getQueryParams().getFirst("runId");
        if (runId == null || runId.isBlank()) {
            throw new InvalidRequestException("runId query parameter is required");
        }
        return runId.trim();
    }
}
