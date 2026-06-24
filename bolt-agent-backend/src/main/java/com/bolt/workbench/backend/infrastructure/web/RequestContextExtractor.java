package com.bolt.workbench.backend.infrastructure.web;

import com.bolt.workbench.backend.common.constants.HeaderNames;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.trace.TraceContext;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.http.HttpCookie;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

@Component
public class RequestContextExtractor {

    public RequestContext extract(ServerWebExchange exchange) {
        Map<String, String> headers = extractHeaders(exchange);
        Map<String, String> cookies = extractCookies(exchange);
        TraceContext traceContext = TraceContext.from(exchange).orElseGet(() -> new TraceContext(
                headers.get(HeaderNames.X_TRACE_ID),
                headers.get(HeaderNames.X_REQUEST_ID)));

        return new RequestContext(
                traceContext.getTraceId(),
                traceContext.getRequestId(),
                headers.get(HeaderNames.X_CLIENT_VERSION),
                headers.get(HeaderNames.X_WORKSPACE_ID),
                headers.get(HeaderNames.X_CONVERSATION_ID),
                headers,
                cookies);
    }

    private Map<String, String> extractHeaders(ServerWebExchange exchange) {
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        exchange.getRequest().getHeaders().forEach((key, values) -> headers.put(key, values.isEmpty() ? null : values.get(0)));
        return headers;
    }

    private Map<String, String> extractCookies(ServerWebExchange exchange) {
        Map<String, String> cookies = new LinkedHashMap<>();
        exchange.getRequest().getCookies().forEach((key, values) -> {
            HttpCookie cookie = values.isEmpty() ? null : values.get(0);
            cookies.put(key, cookie == null ? null : cookie.getValue());
        });
        return cookies;
    }
}
