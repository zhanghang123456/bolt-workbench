package com.bolt.workbench.backend.common.exception;

import lombok.Getter;

import java.util.Map;

@Getter
public class BizException extends RuntimeException {

    private final String code;
    private final Map<String, Object> details;

    public BizException(String code, String message) {
        this(code, message, null, null);
    }

    public BizException(String code, String message, Map<String, Object> details) {
        this(code, message, details, null);
    }

    public BizException(String code, String message, Throwable cause) {
        this(code, message, null, cause);
    }

    public BizException(String code, String message, Map<String, Object> details, Throwable cause) {
        super(message, cause);
        this.code = code;
        this.details = details;
    }
}
