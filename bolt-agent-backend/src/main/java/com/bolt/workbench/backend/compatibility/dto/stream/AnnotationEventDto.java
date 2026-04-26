package com.bolt.workbench.backend.compatibility.dto.stream;

import lombok.Getter;

import java.time.Instant;
import java.util.Map;

@Getter
public class AnnotationEventDto extends StreamEventDto {

    private final String annotationType;
    private final Map<String, Object> payload;

    public AnnotationEventDto(String traceId, Instant timestamp, String annotationType, Map<String, Object> payload) {
        super("annotation", traceId, timestamp);
        this.annotationType = annotationType;
        this.payload = payload;
    }
}
