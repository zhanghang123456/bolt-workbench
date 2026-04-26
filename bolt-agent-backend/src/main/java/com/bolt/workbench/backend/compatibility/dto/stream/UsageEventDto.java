package com.bolt.workbench.backend.compatibility.dto.stream;

import lombok.Getter;

import java.time.Instant;

@Getter
public class UsageEventDto extends StreamEventDto {

    private final Integer inputTokens;
    private final Integer outputTokens;
    private final Integer totalTokens;

    public UsageEventDto(String traceId, Instant timestamp, Integer inputTokens, Integer outputTokens, Integer totalTokens) {
        super("usage", traceId, timestamp);
        this.inputTokens = inputTokens;
        this.outputTokens = outputTokens;
        this.totalTokens = totalTokens;
    }
}
