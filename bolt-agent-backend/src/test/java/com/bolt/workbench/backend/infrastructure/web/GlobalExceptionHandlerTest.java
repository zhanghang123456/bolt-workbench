package com.bolt.workbench.backend.infrastructure.web;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.trace.TraceContext;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.UnsupportedMediaTypeStatusException;

class GlobalExceptionHandlerTest {

    @Test
    void shouldMapBizExceptionToApiError() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
        new TraceContext("trace-1", "request-1").writeTo(exchange);

        var response = handler.handleBizException(
                new BizException(ErrorCodes.INVALID_REQUEST, "bad request", Map.of("field", "message")),
                exchange);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        assertEquals(ErrorCodes.INVALID_REQUEST, response.getBody().getCode());
        assertEquals("trace-1", response.getBody().getTraceId());
    }

    @Test
    void shouldMapCredentialErrorToLegacyApiKeyEnvelope() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/api/chat").build());
        new TraceContext("trace-key", "request-key").writeTo(exchange);

        var response = handler.handleBizException(
                new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key"),
                exchange);

        assertEquals(HttpStatus.UNAUTHORIZED, response.getStatusCode());
        assertEquals("Invalid or missing API key", response.getBody().getMessage());
        assertEquals(401, response.getBody().getStatusCode());
        assertEquals(false, response.getBody().getIsRetryable());
        assertEquals("unknown", response.getBody().getProvider());
        assertEquals(true, response.getBody().isError());
    }

    @Test
    void shouldMapUnsupportedMediaTypeTo415() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post("/api/llmcall").build());
        new TraceContext("trace-media", "request-media").writeTo(exchange);

        var response = handler.handleUnsupportedMediaType(
                new UnsupportedMediaTypeStatusException("Content type is not supported"),
                exchange);

        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, response.getStatusCode());
        assertEquals(ErrorCodes.UNSUPPORTED_MEDIA_TYPE, response.getBody().getCode());
        assertEquals("Unsupported media type. Please use Content-Type: application/json.", response.getBody().getMessage());
        assertEquals(415, response.getBody().getStatusCode());
        assertEquals(false, response.getBody().getIsRetryable());
        assertEquals("UnsupportedMediaTypeStatusException", response.getBody().getDetails().get("exception"));
        assertEquals("application/json", response.getBody().getDetails().get("expectedContentType"));
        assertEquals("trace-media", response.getBody().getTraceId());
    }

    @Test
    void shouldMapUnknownExceptionToInternalError() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/test").build());
        new TraceContext("trace-2", "request-2").writeTo(exchange);

        var response = handler.handleException(new IllegalStateException("boom"), exchange);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
        assertEquals(ErrorCodes.INTERNAL_ERROR, response.getBody().getCode());
        assertEquals("trace-2", response.getBody().getTraceId());
    }
}
