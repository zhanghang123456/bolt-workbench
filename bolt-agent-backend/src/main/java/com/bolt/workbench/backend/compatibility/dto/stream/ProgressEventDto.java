package com.bolt.workbench.backend.compatibility.dto.stream;

import lombok.Getter;

import java.time.Instant;

@Getter
public class ProgressEventDto extends StreamEventDto {

    private final String stage;
    private final String message;
    private final Integer progress;

    public ProgressEventDto(String traceId, Instant timestamp, String stage, String message, Integer progress) {
        super("progress", traceId, timestamp);
        this.stage = stage;
        this.message = message;
        this.progress = progress;
    }
}
