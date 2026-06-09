package com.bolt.workbench.backend.modules.llm.api.mapper;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import lombok.Builder;
import lombok.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Map;

/**
 * 将 LLM 相关异常统一压成 legacy 错误语义，避免 llmcall/enhancer 与全局异常结构混用。
 */
@Component
public class LlmExceptionMapper {

    private static final String UNKNOWN_PROVIDER = "unknown";

    private final CredentialRedactor credentialRedactor;

    public LlmExceptionMapper() {
        this(new CredentialRedactor());
    }

    @Autowired
    public LlmExceptionMapper(CredentialRedactor credentialRedactor) {
        this.credentialRedactor = credentialRedactor;
    }

    /**
     * 非流式 llmcall 需要同时拿到 HTTP status 与 legacy JSON body。
     */
    public LegacyErrorMapping toLegacyError(
            Throwable throwable,
            RequestContext requestContext,
            String fallbackProvider) {
        ErrorDescriptor descriptor = describe(throwable, fallbackProvider);
        CommonResponseMetadataDto metadata = new CommonResponseMetadataDto(
                requestContext == null ? null : requestContext.getTraceId(),
                requestContext == null ? null : requestContext.getRequestId(),
                requestContext == null || requestContext.getClientVersion() == null
                        ? null
                        : Map.of("clientVersion", requestContext.getClientVersion()));
        return LegacyErrorMapping.builder()
                .status(descriptor.getStatus())
                .message(descriptor.getMessage())
                .body(new LegacyErrorBody(
                        true,
                        descriptor.getMessage(),
                        descriptor.getStatus().value(),
                        descriptor.isRetryable(),
                        descriptor.getProvider(),
                        metadata))
                .build();
    }

    /**
     * 流式 preflight 只消费 status/message，开始写流后仍由调用方负责静默中断。
     */
    public LegacyErrorMapping toPreflightError(
            Throwable throwable,
            RequestContext requestContext,
            String fallbackProvider) {
        return toLegacyError(throwable, requestContext, fallbackProvider);
    }

    private ErrorDescriptor describe(Throwable throwable, String fallbackProvider) {
        String provider = resolveProvider(throwable, fallbackProvider);
        if (throwable instanceof BizException bizException) {
            return describeBizException(bizException, provider);
        }

        String rawMessage = sanitize(throwable == null ? null : throwable.getMessage());
        if (isApiKeyError(rawMessage)) {
            return new ErrorDescriptor(HttpStatus.UNAUTHORIZED, "Invalid or missing API key", false, provider);
        }
        if (isTokenLimitError(rawMessage)) {
            return new ErrorDescriptor(HttpStatus.BAD_REQUEST, "Token limit error: " + rawMessage, false, provider);
        }
        if (isRateLimitError(rawMessage, throwable)) {
            return new ErrorDescriptor(HttpStatus.TOO_MANY_REQUESTS, defaultMessage(rawMessage), true, provider);
        }
        if (isTimeoutError(rawMessage, throwable)) {
            return new ErrorDescriptor(HttpStatus.GATEWAY_TIMEOUT, defaultMessage(rawMessage), true, provider);
        }
        if (isUnavailableError(rawMessage, throwable)) {
            return new ErrorDescriptor(HttpStatus.BAD_GATEWAY, defaultMessage(rawMessage), true, provider);
        }
        return new ErrorDescriptor(HttpStatus.INTERNAL_SERVER_ERROR, defaultMessage(rawMessage), true, provider);
    }

    private ErrorDescriptor describeBizException(BizException exception, String provider) {
        String message = sanitize(exception.getMessage());
        return switch (exception.getCode()) {
            case ErrorCodes.CREDENTIAL_NOT_FOUND, ErrorCodes.CREDENTIAL_INVALID ->
                    new ErrorDescriptor(HttpStatus.UNAUTHORIZED, "Invalid or missing API key", false, provider);
            case ErrorCodes.INVALID_MODEL ->
                    new ErrorDescriptor(HttpStatus.BAD_REQUEST, normalizeModelMessage(message), false, provider);
            case ErrorCodes.INVALID_PROVIDER ->
                    new ErrorDescriptor(HttpStatus.BAD_REQUEST, normalizeProviderMessage(message), false, provider);
            case ErrorCodes.INVALID_REQUEST -> {
                if (isTokenLimitError(message)) {
                    yield new ErrorDescriptor(HttpStatus.BAD_REQUEST, "Token limit error: " + message, false, provider);
                }
                yield new ErrorDescriptor(HttpStatus.BAD_REQUEST, defaultMessage(message), false, provider);
            }
            default -> new ErrorDescriptor(HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred", true, provider);
        };
    }

    private String resolveProvider(Throwable throwable, String fallbackProvider) {
        if (throwable instanceof BizException bizException) {
            Object provider = readDetail(bizException.getDetails(), "provider");
            if (provider instanceof String value && !value.isBlank()) {
                return value;
            }
        }
        return hasText(fallbackProvider) ? fallbackProvider : UNKNOWN_PROVIDER;
    }

    private Object readDetail(Map<String, Object> details, String key) {
        return details == null ? null : details.get(key);
    }

    private String normalizeModelMessage(String message) {
        if (!hasText(message)) {
            return "Invalid or missing model";
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        if (normalized.contains("not found")) {
            return "Model not found";
        }
        if (normalized.contains("required") || normalized.contains("missing") || normalized.contains("invalid")) {
            return "Invalid or missing model";
        }
        return sanitize(message);
    }

    private String normalizeProviderMessage(String message) {
        if (!hasText(message)) {
            return "Invalid or missing provider";
        }
        String normalized = message.toLowerCase(Locale.ROOT);
        if (normalized.contains("not found") || normalized.contains("unsupported")) {
            return "Provider not found";
        }
        if (normalized.contains("required") || normalized.contains("missing") || normalized.contains("invalid")) {
            return "Invalid or missing provider";
        }
        return sanitize(message);
    }

    private boolean isApiKeyError(String message) {
        return containsIgnoreCase(message, "api key");
    }

    private boolean isTokenLimitError(String message) {
        return containsIgnoreCase(message, "max_tokens")
                || containsIgnoreCase(message, "token")
                || containsIgnoreCase(message, "exceed")
                || containsIgnoreCase(message, "maximum")
                || containsIgnoreCase(message, "context window")
                || containsIgnoreCase(message, "completion limit");
    }

    private boolean isRateLimitError(String message, Throwable throwable) {
        return containsIgnoreCase(message, "rate limit")
                || containsIgnoreCase(message, "too many requests")
                || containsIgnoreCase(classNameOf(throwable), "ratelimit");
    }

    private boolean isTimeoutError(String message, Throwable throwable) {
        return containsIgnoreCase(message, "timeout")
                || containsIgnoreCase(message, "timed out")
                || containsIgnoreCase(classNameOf(throwable), "timeout");
    }

    private boolean isUnavailableError(String message, Throwable throwable) {
        return containsIgnoreCase(message, "unavailable")
                || containsIgnoreCase(message, "temporarily unavailable")
                || containsIgnoreCase(message, "connection reset")
                || containsIgnoreCase(classNameOf(throwable), "connect");
    }

    private String classNameOf(Throwable throwable) {
        return throwable == null ? null : throwable.getClass().getSimpleName();
    }

    private String defaultMessage(String message) {
        return hasText(message) ? sanitize(message) : "An unexpected error occurred";
    }

    private String sanitize(String message) {
        return credentialRedactor.redact(message);
    }

    private boolean containsIgnoreCase(String source, String token) {
        return hasText(source) && source.toLowerCase(Locale.ROOT).contains(token.toLowerCase(Locale.ROOT));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    @Value
    @Builder
    public static class LegacyErrorMapping {
        HttpStatus status;
        String message;
        LegacyErrorBody body;
    }

    @Value
    @Builder
    public static class LegacyErrorBody {
        boolean error;
        String message;
        int statusCode;
        boolean retryable;
        String provider;
        CommonResponseMetadataDto metadata;
    }

    @Value
    private static class ErrorDescriptor {
        HttpStatus status;
        String message;
        boolean retryable;
        String provider;
    }
}
