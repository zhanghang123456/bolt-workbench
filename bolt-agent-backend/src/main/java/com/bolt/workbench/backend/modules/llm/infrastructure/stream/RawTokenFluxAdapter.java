package com.bolt.workbench.backend.modules.llm.infrastructure.stream;

import lombok.NoArgsConstructor;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.nio.charset.StandardCharsets;
import java.util.Objects;

/**
 * 负责将原始 token 流编码为 DataBuffer，确保输出过程中不追加任何 framing。
 */
@Component
@NoArgsConstructor
public class RawTokenFluxAdapter {

    /**
     * 统一使用 UTF-8 编码每个 token，并保留 token 原始边界与内容。
     */
    public Flux<DataBuffer> adapt(Flux<String> tokens) {
        Flux<String> safeTokens = tokens == null ? Flux.empty() : tokens;
        return safeTokens
                .filter(Objects::nonNull)
                .map(token -> DefaultDataBufferFactory.sharedInstance.wrap(token.getBytes(StandardCharsets.UTF_8)));
    }
}
