package com.bolt.workbench.backend.modules.model.infrastructure.health;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.health.ProviderFailureClassifier;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Component;

/**
 * 默认失败分类器，通过错误码、异常类型和脱敏后的错误文本生成稳定分类。
 */
@Component
public class DefaultProviderFailureClassifier implements ProviderFailureClassifier {

    @Override
    public ProviderFailureCategory classify(Throwable throwable) {
        if (throwable instanceof BizException bizException) {
            return classifyBizException(bizException);
        }
        return classifyByTypeAndMessage(throwable);
    }

    /**
     * 业务异常优先走错误码分类，避免把统一校验错误误判为 provider 5xx。
     */
    private ProviderFailureCategory classifyBizException(BizException exception) {
        String message = lower(exception.getMessage());
        return switch (exception.getCode()) {
            case ErrorCodes.CREDENTIAL_NOT_FOUND -> ProviderFailureCategory.CREDENTIAL_MISSING;
            case ErrorCodes.CREDENTIAL_INVALID -> ProviderFailureCategory.AUTH_FAILED;
            case ErrorCodes.INVALID_MODEL -> contains(message, "not found")
                    ? ProviderFailureCategory.MODEL_NOT_FOUND
                    : ProviderFailureCategory.INVALID_REQUEST;
            case ErrorCodes.INVALID_PROVIDER -> contains(message, "unsupported")
                    ? ProviderFailureCategory.UNSUPPORTED_CAPABILITY
                    : ProviderFailureCategory.CONFIGURATION_ERROR;
            case ErrorCodes.INVALID_REQUEST -> classifyInvalidRequest(message);
            default -> classifyByTypeAndMessage(exception);
        };
    }

    /**
     * 对 provider adapter、LangChain4j、网络层异常统一做文本与类型识别。
     */
    private ProviderFailureCategory classifyByTypeAndMessage(Throwable throwable) {
        String message = lower(throwable == null ? null : throwable.getMessage());
        String className = lower(throwable == null ? null : throwable.getClass().getSimpleName());
        if (isTimeout(throwable, message, className)) {
            return ProviderFailureCategory.TIMEOUT;
        }
        if (isNetwork(throwable, message, className)) {
            return ProviderFailureCategory.NETWORK_ERROR;
        }
        if (containsAny(message, "401", "403", "unauthorized", "forbidden", "invalid api key", "api key")) {
            return ProviderFailureCategory.AUTH_FAILED;
        }
        if (containsAny(message, "429", "rate limit", "too many requests") || contains(className, "ratelimit")) {
            return ProviderFailureCategory.RATE_LIMITED;
        }
        if (containsAny(message, "model not found", "no such model", "404")) {
            return ProviderFailureCategory.MODEL_NOT_FOUND;
        }
        if (containsAny(message, "context length", "context window", "maximum context", "token limit")) {
            return ProviderFailureCategory.CONTEXT_LENGTH_EXCEEDED;
        }
        if (containsAny(message, "unsupported", "not support", "capability")) {
            return ProviderFailureCategory.UNSUPPORTED_CAPABILITY;
        }
        if (containsAny(message, "missing credential", "credential missing", "missing api key", "no api key")) {
            return ProviderFailureCategory.CREDENTIAL_MISSING;
        }
        if (containsAny(message, "http 500", "http 502", "http 503", "http 504", "status 500", "status 502", "status 503", "status 504")) {
            return ProviderFailureCategory.PROVIDER_5XX;
        }
        if (containsAny(message, "400", "bad request", "invalid request")) {
            return ProviderFailureCategory.INVALID_REQUEST;
        }
        return ProviderFailureCategory.UNKNOWN;
    }

    private ProviderFailureCategory classifyInvalidRequest(String message) {
        if (containsAny(message, "context length", "context window", "token", "exceed", "maximum")) {
            return ProviderFailureCategory.CONTEXT_LENGTH_EXCEEDED;
        }
        if (containsAny(message, "unsupported", "streaming", "capability")) {
            return ProviderFailureCategory.UNSUPPORTED_CAPABILITY;
        }
        return ProviderFailureCategory.INVALID_REQUEST;
    }

    private boolean isTimeout(Throwable throwable, String message, String className) {
        return throwable instanceof TimeoutException
                || throwable instanceof SocketTimeoutException
                || containsAny(message, "timeout", "timed out")
                || contains(className, "timeout");
    }

    private boolean isNetwork(Throwable throwable, String message, String className) {
        return throwable instanceof IOException
                || throwable instanceof ConnectException
                || throwable instanceof UnknownHostException
                || containsAny(message, "connection reset", "connection refused", "unknown host", "network")
                || containsAny(className, "connect", "network");
    }

    private boolean containsAny(String source, String... tokens) {
        for (String token : tokens) {
            if (contains(source, token)) {
                return true;
            }
        }
        return false;
    }

    private boolean contains(String source, String token) {
        return source != null && token != null && source.contains(token.toLowerCase(Locale.ROOT));
    }

    private String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }
}
