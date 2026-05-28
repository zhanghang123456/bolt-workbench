package com.bolt.workbench.backend.infrastructure.web;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * typed SSE v2 writer：只输出标准 SSE frame，不设置 legacy Vercel data stream header。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class TypedSseResponseWriter {

    public static final String CHAT_STREAM_HEADER = "X-Bolt-Chat-Stream";
    private static final MediaType TEXT_EVENT_STREAM_UTF8 = new MediaType("text", "event-stream", StandardCharsets.UTF_8);

    private final ObjectMapper objectMapper;

    /**
     * 写入 typed chat event 流；客户端断连按正常取消处理，不包装成 provider error。
     */
    public Mono<Void> write(ServerHttpResponse response, Publisher<ChatStreamEvent> events) {
        applyHeaders(response);
        Flux<DataBuffer> buffers = Flux.from(events)
                .map(this::frame)
                .map(frame -> response.bufferFactory().wrap(frame.getBytes(StandardCharsets.UTF_8)))
                .onErrorMap(this::wrapSerializationError);
        return response.writeWith(buffers)
                .onErrorResume(this::isClientDisconnect, exception -> {
                    log.debug("typed SSE client disconnected: {}", exception.toString());
                    return Mono.empty();
                });
    }

    /**
     * 生成单条标准 SSE frame，供 writer 与 contract test 共用同一序列化逻辑。
     */
    public String frame(ChatStreamEvent event) {
        try {
            return "event: " + event.getType().getWireName() + "\n"
                    + "data: " + objectMapper.writeValueAsString(event.getData()) + "\n\n";
        } catch (JsonProcessingException exception) {
            throw new BizException(ErrorCodes.STREAM_SERIALIZATION_ERROR, "Failed to serialize typed SSE event", exception);
        }
    }

    /**
     * 心跳使用 SSE comment，不占用业务 event 类型空间。
     */
    public String heartbeat(Instant timestamp) {
        return ": ping " + (timestamp == null ? Instant.now() : timestamp) + "\n\n";
    }

    private void applyHeaders(ServerHttpResponse response) {
        response.getHeaders().setContentType(TEXT_EVENT_STREAM_UTF8);
        response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-cache, no-transform");
        response.getHeaders().set(HttpHeaders.CONNECTION, "keep-alive");
        response.getHeaders().set("X-Accel-Buffering", "no");
        response.getHeaders().set(CHAT_STREAM_HEADER, "v2");
    }

    private Throwable wrapSerializationError(Throwable exception) {
        if (exception instanceof BizException) {
            return exception;
        }
        return new BizException(ErrorCodes.STREAM_WRITE_ERROR, "Failed to write typed SSE response", exception);
    }

    private boolean isClientDisconnect(Throwable exception) {
        if (exception instanceof IOException) {
            return true;
        }
        String message = exception.getMessage() == null ? "" : exception.getMessage().toLowerCase();
        String typeName = exception.getClass().getName().toLowerCase();
        return typeName.contains("aborted")
                || message.contains("broken pipe")
                || message.contains("connection reset")
                || message.contains("client disconnected");
    }
}
