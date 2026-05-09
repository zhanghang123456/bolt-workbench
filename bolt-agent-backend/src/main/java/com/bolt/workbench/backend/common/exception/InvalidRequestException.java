package com.bolt.workbench.backend.common.exception;

import com.bolt.workbench.backend.common.constants.ErrorCodes;

import java.util.Map;

/**
 * Explicit business exception for predictable invalid request/input errors.
 */
public class InvalidRequestException extends BizException {

    public InvalidRequestException(String message) {
        super(ErrorCodes.INVALID_REQUEST, message);
    }

    public InvalidRequestException(String message, Map<String, Object> details) {
        super(ErrorCodes.INVALID_REQUEST, message, details);
    }

    public InvalidRequestException(String message, Throwable cause) {
        super(ErrorCodes.INVALID_REQUEST, message, cause);
    }

    public InvalidRequestException(String message, Map<String, Object> details, Throwable cause) {
        super(ErrorCodes.INVALID_REQUEST, message, details, cause);
    }
}
