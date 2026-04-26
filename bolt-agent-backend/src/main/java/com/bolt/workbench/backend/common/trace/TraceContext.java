package com.bolt.workbench.backend.common.trace;

import lombok.Value;

import java.util.Optional;
import org.springframework.web.server.ServerWebExchange;

@Value
public class TraceContext {

    public static final String EXCHANGE_ATTRIBUTE = TraceContext.class.getName();
    public static final String REACTOR_CONTEXT_KEY = EXCHANGE_ATTRIBUTE;
    String traceId;
    String requestId;

    public void writeTo(ServerWebExchange exchange) {
        exchange.getAttributes().put(EXCHANGE_ATTRIBUTE, this);
    }

    public static Optional<TraceContext> from(ServerWebExchange exchange) {
        return Optional.ofNullable(exchange.getAttribute(EXCHANGE_ATTRIBUTE));
    }
}
