package com.bolt.workbench.backend.common.exception;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@NoArgsConstructor
public class ApiErrorDto {

    private String code;
    private String message;
    private String traceId;
    private Map<String, Object> details;
    private boolean error;
    private Integer statusCode;
    private Boolean isRetryable;
    private String provider;

    public ApiErrorDto(String code, String message, String traceId, Map<String, Object> details) {
        this(code, message, traceId, details, true, 500, true, "unknown");
    }

    public ApiErrorDto(
            String code,
            String message,
            String traceId,
            Map<String, Object> details,
            boolean error,
            Integer statusCode,
            Boolean isRetryable,
            String provider) {
        this.code = code;
        this.message = message;
        this.traceId = traceId;
        this.details = details;
        this.error = error;
        this.statusCode = statusCode;
        this.isRetryable = isRetryable;
        this.provider = provider;
    }
}
