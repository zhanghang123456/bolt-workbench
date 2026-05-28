package com.bolt.workbench.backend.modules.llm.infrastructure.providerstream;

import lombok.Builder;
import lombok.Value;

/**
 * OpenAI-compatible raw SSE data 行的内部包装，仅供 normalizer 消费，不进入 chat controller。
 */
@Value
@Builder
public class ProviderStreamChunk {

    String data;
    boolean done;
    String errorCode;
    String errorMessage;

    public static ProviderStreamChunk data(String data) {
        return ProviderStreamChunk.builder().data(data).build();
    }

    public static ProviderStreamChunk done() {
        return ProviderStreamChunk.builder().done(true).build();
    }

    public static ProviderStreamChunk error(String code, String message) {
        return ProviderStreamChunk.builder().errorCode(code).errorMessage(message).build();
    }

    public boolean error() {
        return errorCode != null || errorMessage != null;
    }
}
