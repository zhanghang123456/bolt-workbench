package com.bolt.workbench.backend.modules.chat.infrastructure.stream;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import org.reactivestreams.Publisher;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.publisher.Mono;

/**
 * 定义 Chat 流事件写入 HTTP 响应的接口。
 */
public interface ChatStreamWriter {

    /**
     * 将流事件写入 HTTP 响应。
     */
    Mono<Void> write(ServerHttpResponse response, Publisher<? extends StreamEventDto> events);
}
