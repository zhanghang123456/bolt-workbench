package com.bolt.workbench.backend.compatibility.dto.stream;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.time.Instant;

@Getter
@RequiredArgsConstructor
public abstract class StreamEventDto {

    private final String eventType;
    private final String traceId;
    private final Instant timestamp;
}
