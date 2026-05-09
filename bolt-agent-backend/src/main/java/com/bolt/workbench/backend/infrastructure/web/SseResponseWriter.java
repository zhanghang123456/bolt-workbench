package com.bolt.workbench.backend.infrastructure.web;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.contract.serializer.StreamEventSerializer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import java.nio.charset.StandardCharsets;
import org.reactivestreams.Publisher;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
@RequiredArgsConstructor
@Slf4j
public class SseResponseWriter {

    public static final String DATA_STREAM_HEADER = "x-vercel-ai-data-stream";

    private final StreamEventSerializer streamEventSerializer;

    public Mono<Void> write(ServerHttpResponse response, Publisher<? extends StreamEventDto> events) {
        response.getHeaders().setContentType(MediaType.TEXT_EVENT_STREAM);
        response.getHeaders().set(HttpHeaders.CONNECTION, "keep-alive");
        response.getHeaders().set(HttpHeaders.CACHE_CONTROL, "no-cache");
        response.getHeaders().set("Text-Encoding", "chunked");
        response.getHeaders().set(DATA_STREAM_HEADER, "v1");

        Flux<String> payload = Flux.from(events)
                .map(streamEventSerializer::serialize)
                .onErrorMap(exception -> {
                    if (exception instanceof BizException) {
                        return exception;
                    }
                    log.warn("SSE response stream failed before write completion: {}", exception.toString(), exception);
                    return new BizException(ErrorCodes.STREAM_WRITE_ERROR, "Failed to write SSE response", exception);
                });

        return response.writeWith(payload.map(item -> DefaultDataBufferFactory.sharedInstance.wrap(
                item.getBytes(StandardCharsets.UTF_8))));
    }
}
