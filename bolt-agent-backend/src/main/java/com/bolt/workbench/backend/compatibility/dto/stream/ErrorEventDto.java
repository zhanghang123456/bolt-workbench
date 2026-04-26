package com.bolt.workbench.backend.compatibility.dto.stream;

import lombok.Getter;

import java.time.Instant;
import java.util.Map;

@Getter
public class ErrorEventDto extends StreamEventDto {

    private final String code;
    private final String message;
    private final Map<String, Object> details;

    public ErrorEventDto(String traceId, Instant timestamp, String code, String message, Map<String, Object> details) {
        super("error", traceId, timestamp);
        this.code = code;
        this.message = message;
        this.details = details;
    }
}
