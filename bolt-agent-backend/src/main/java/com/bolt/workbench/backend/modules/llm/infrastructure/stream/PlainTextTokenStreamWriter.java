package com.bolt.workbench.backend.modules.llm.infrastructure.stream;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 统一向 WebFlux response 写出 raw text token 流，避免被框架编码成标准 SSE。
 */
@Component
@RequiredArgsConstructor
public class PlainTextTokenStreamWriter {

    private final RawTokenFluxAdapter rawTokenFluxAdapter;

    /**
     * 设置 raw streaming 所需响应头，并按原始 token 内容写回响应体。
     */
    public Mono<Void> write(ServerHttpResponse response, Flux<String> tokens, MediaType contentType) {
        response.getHeaders().setContentType(contentType);
        response.getHeaders().setCacheControl("no-cache");
        response.getHeaders().set("X-Accel-Buffering", "no");
        if (contentType != null && MediaType.TEXT_EVENT_STREAM.isCompatibleWith(contentType)) {
            response.getHeaders().set(HttpHeaders.CONNECTION, "keep-alive");
        }
        return response.writeWith(rawTokenFluxAdapter.adapt(tokens));
    }
}
