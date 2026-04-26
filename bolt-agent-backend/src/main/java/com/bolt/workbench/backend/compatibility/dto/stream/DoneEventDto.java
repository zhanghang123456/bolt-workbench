package com.bolt.workbench.backend.compatibility.dto.stream;

import lombok.Getter;

import java.time.Instant;

@Getter
public class DoneEventDto extends StreamEventDto {

    private final String finishReason;

    public DoneEventDto(String traceId, Instant timestamp, String finishReason) {
        super("done", traceId, timestamp);
        this.finishReason = finishReason;
    }
}
