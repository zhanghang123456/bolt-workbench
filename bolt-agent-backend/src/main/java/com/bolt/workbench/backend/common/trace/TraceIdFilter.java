package com.bolt.workbench.backend.common.trace;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import java.util.UUID;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

public class TraceIdFilter implements WebFilter {

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        String traceId = resolveOrGenerate(exchange, HeaderNames.X_TRACE_ID);
        String requestId = resolveOrGenerate(exchange, HeaderNames.X_REQUEST_ID);

        TraceContext traceContext = new TraceContext(traceId, requestId);
        traceContext.writeTo(exchange);

        exchange.getResponse().getHeaders().set(HeaderNames.X_TRACE_ID, traceId);
        exchange.getResponse().getHeaders().set(HeaderNames.X_REQUEST_ID, requestId);

        return chain.filter(exchange)
                .contextWrite(context -> context.put(TraceContext.REACTOR_CONTEXT_KEY, traceContext));
    }

    private String resolveOrGenerate(ServerWebExchange exchange, String headerName) {
        String value = exchange.getRequest().getHeaders().getFirst(headerName);
        if (value == null || value.isBlank()) {
            return UUID.randomUUID().toString().replace("-", "");
        }
        return value;
    }
}
