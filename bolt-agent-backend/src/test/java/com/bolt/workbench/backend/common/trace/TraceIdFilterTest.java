package com.bolt.workbench.backend.common.trace;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;

class TraceIdFilterTest {

    @Test
    void shouldGenerateAndExposeTraceHeaders() {
        TraceIdFilter filter = new TraceIdFilter();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
        WebFilterChain chain = serverWebExchange -> Mono.empty();

        filter.filter(exchange, chain).block();

        TraceContext traceContext = TraceContext.from(exchange).orElseThrow();
        assertNotNull(traceContext.getTraceId());
        assertFalse(traceContext.getTraceId().isBlank());
        assertEquals(traceContext.getTraceId(), exchange.getResponse().getHeaders().getFirst(HeaderNames.X_TRACE_ID));
        assertEquals(traceContext.getRequestId(), exchange.getResponse().getHeaders().getFirst(HeaderNames.X_REQUEST_ID));
    }
}
