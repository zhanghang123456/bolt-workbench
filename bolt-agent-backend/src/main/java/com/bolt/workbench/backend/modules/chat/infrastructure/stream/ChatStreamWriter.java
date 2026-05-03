package com.bolt.workbench.backend.modules.chat.infrastructure.stream;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import org.reactivestreams.Publisher;
import org.springframework.http.server.reactive.ServerHttpResponse;
import reactor.core.publisher.Mono;

/**
 * 预留 Chat 专用写流实现边界，后续再接入现有 legacy SSE 输出组件。
 */
public interface ChatStreamWriter {

    /**
     * 将流事件写入 HTTP 响应，具体 framing 和 header 处理留待后续任务实现。
     */
    Mono<Void> write(ServerHttpResponse response, Publisher<? extends StreamEventDto> events);
}
