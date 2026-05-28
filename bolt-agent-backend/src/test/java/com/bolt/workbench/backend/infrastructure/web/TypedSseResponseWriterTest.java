package com.bolt.workbench.backend.infrastructure.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;
import reactor.core.publisher.Flux;

class TypedSseResponseWriterTest {

    private final TypedSseResponseWriter writer = new TypedSseResponseWriter(new ObjectMapper());

    /**
     * 验证 typed SSE writer 写出 v2 header 与标准 SSE frame，不携带 legacy 前缀行。
     */
    @Test
    void shouldWriteTypedSseFrameAndHeaders() {
        MockServerHttpResponse response = new MockServerHttpResponse();
        ChatStreamEvent event = ChatStreamEvent.of(ChatStreamEventType.MESSAGE_DELTA, Map.of(
                "messageId", "msg-1",
                "delta", "hello"));

        writer.write(response, Flux.just(event)).block();
        String body = response.getBodyAsString().block();

        assertEquals("text/event-stream;charset=UTF-8", response.getHeaders().getFirst(HttpHeaders.CONTENT_TYPE));
        assertEquals("no-cache, no-transform", response.getHeaders().getFirst(HttpHeaders.CACHE_CONTROL));
        assertEquals("keep-alive", response.getHeaders().getFirst(HttpHeaders.CONNECTION));
        assertEquals("no", response.getHeaders().getFirst("X-Accel-Buffering"));
        assertEquals("v2", response.getHeaders().getFirst("X-Bolt-Chat-Stream"));
        assertFalse(response.getHeaders().containsKey(SseResponseWriter.DATA_STREAM_HEADER));
        assertTrue(body.startsWith("event: message.delta\n"));
        assertTrue(body.contains("data: {"));
        assertTrue(body.endsWith("\n\n"));
        assertFalse(body.contains("0:"));
        assertFalse(body.contains("2:"));
        assertFalse(body.contains("8:"));
        assertFalse(body.contains("d:"));
    }

    /**
     * 心跳使用 SSE comment，避免占用业务事件类型并保持代理链路活跃。
     */
    @Test
    void shouldRenderHeartbeatComment() {
        assertEquals(": ping 2026-05-02T00:00:00Z\n\n", writer.heartbeat(Instant.parse("2026-05-02T00:00:00Z")));
    }
}
