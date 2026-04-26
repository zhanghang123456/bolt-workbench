package com.bolt.workbench.backend.infrastructure.web;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.ApiErrorDto;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.trace.TraceContext;
import jakarta.validation.ConstraintViolationException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.bind.support.WebExchangeBindException;

@Order(-1)
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiErrorDto> handleBizException(BizException exception, ServerWebExchange exchange) {
        return ResponseEntity.badRequest()
                .body(new ApiErrorDto(
                        exception.getCode(),
                        exception.getMessage(),
                        resolveTraceId(exchange),
                        exception.getDetails()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiErrorDto> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException exception,
            ServerWebExchange exchange) {
        return ResponseEntity.badRequest()
                .body(new ApiErrorDto(
                        ErrorCodes.INVALID_REQUEST,
                        "Request validation failed",
                        resolveTraceId(exchange),
                        buildValidationDetails(exception.getBindingResult().getFieldErrors())));
    }

    @ExceptionHandler(WebExchangeBindException.class)
    public ResponseEntity<ApiErrorDto> handleWebExchangeBindException(
            WebExchangeBindException exception,
            ServerWebExchange exchange) {
        return ResponseEntity.badRequest()
                .body(new ApiErrorDto(
                        ErrorCodes.INVALID_REQUEST,
                        "Request validation failed",
                        resolveTraceId(exchange),
                        buildValidationDetails(exception.getFieldErrors())));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiErrorDto> handleConstraintViolationException(
            ConstraintViolationException exception,
            ServerWebExchange exchange) {
        Map<String, Object> details = Map.of(
                "violations",
                exception.getConstraintViolations().stream()
                        .map(violation -> Map.of(
                                "path", violation.getPropertyPath().toString(),
                                "message", violation.getMessage()))
                        .toList());

        return ResponseEntity.badRequest()
                .body(new ApiErrorDto(
                        ErrorCodes.INVALID_REQUEST,
                        "Request validation failed",
                        resolveTraceId(exchange),
                        details));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiErrorDto> handleException(Exception exception, ServerWebExchange exchange) {
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiErrorDto(
                        ErrorCodes.INTERNAL_ERROR,
                        "Internal server error",
                        resolveTraceId(exchange),
                        Map.of("exception", exception.getClass().getSimpleName())));
    }

    private Map<String, Object> buildValidationDetails(Iterable<FieldError> fieldErrors) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put(
                "fieldErrors",
                ((fieldErrors instanceof java.util.Collection<FieldError> collection) ? collection : toList(fieldErrors))
                        .stream()
                        .map(fieldError -> Map.of(
                                "field", fieldError.getField(),
                                "message", fieldError.getDefaultMessage()))
                        .collect(Collectors.toList()));
        return details;
    }

    private java.util.List<FieldError> toList(Iterable<FieldError> fieldErrors) {
        java.util.List<FieldError> items = new java.util.ArrayList<>();
        fieldErrors.forEach(items::add);
        return items;
    }

    private String resolveTraceId(ServerWebExchange exchange) {
        return TraceContext.from(exchange)
                .map(TraceContext::getTraceId)
                .orElse(null);
    }
}
