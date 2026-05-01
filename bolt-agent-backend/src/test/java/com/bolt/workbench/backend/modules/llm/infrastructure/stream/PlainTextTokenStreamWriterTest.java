package com.bolt.workbench.backend.modules.llm.infrastructure.stream;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpResponse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class PlainTextTokenStreamWriterTest {

    private final PlainTextTokenStreamWriter writer = new PlainTextTokenStreamWriter(new RawTokenFluxAdapter());

    /**
     * 验证 text/event-stream 头下仍然写出 raw text，不含 SSE 或 JSON 包装。
     */
    @Test
    void shouldWriteRawTextBodyForEventStreamContentType() {
        MockServerHttpResponse response = new MockServerHttpResponse();

        writer.write(response, reactor.core.publisher.Flux.just("hel", "lo"), MediaType.TEXT_EVENT_STREAM).block();

        String body = response.getBodyAsString().block();
        assertEquals("hello", body);
        assertEquals(MediaType.TEXT_EVENT_STREAM, response.getHeaders().getContentType());
        assertEquals("no-cache", response.getHeaders().getCacheControl());
        assertEquals("no", response.getHeaders().getFirst("X-Accel-Buffering"));
        assertEquals("keep-alive", response.getHeaders().getFirst(HttpHeaders.CONNECTION));
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\""));
    }

    /**
     * 验证普通 text/plain 写出也保持 UTF-8 raw token 拼接且不追加 keep-alive。
     */
    @Test
    void shouldWriteRawTextBodyForPlainTextContentType() {
        MockServerHttpResponse response = new MockServerHttpResponse();
        MediaType contentType = MediaType.parseMediaType("text/plain; charset=utf-8");

        writer.write(response, reactor.core.publisher.Flux.just("你", "好"), contentType).block();

        assertEquals("你好", response.getBodyAsString().block());
        assertEquals(contentType, response.getHeaders().getContentType());
        assertEquals("no-cache", response.getHeaders().getCacheControl());
        assertEquals("no", response.getHeaders().getFirst("X-Accel-Buffering"));
        assertEquals(null, response.getHeaders().getFirst(HttpHeaders.CONNECTION));
    }
}
