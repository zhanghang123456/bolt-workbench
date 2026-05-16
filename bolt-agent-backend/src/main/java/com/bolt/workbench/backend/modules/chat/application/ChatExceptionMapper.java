package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.ErrorEventDto;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 将 started 后异常压成 chat 流内错误事件，避免把敏感 provider 明细直接暴露给前端。
 */
@Component
public class ChatExceptionMapper {

    private final CredentialRedactor credentialRedactor;

    public ChatExceptionMapper() {
        this(new CredentialRedactor());
    }

    @Autowired
    public ChatExceptionMapper(CredentialRedactor credentialRedactor) {
        this.credentialRedactor = credentialRedactor;
    }

    /**
     * 只输出最小安全错误信息，started 后由流内 error 事件自行结束响应。
     */
    public ErrorEventDto toErrorEvent(String traceId, Throwable throwable) {
        return new ErrorEventDto(
                traceId,
                Instant.now(),
                resolveCode(throwable),
                resolveMessage(throwable),
                Map.of());
    }

    public String resolveCode(Throwable throwable) {
        if (throwable instanceof BizException bizException && bizException.getCode() != null && !bizException.getCode().isBlank()) {
            return bizException.getCode();
        }
        return ErrorCodes.INTERNAL_ERROR;
    }

    /**
     * 认证类错误统一归一化，业务可见消息也先脱敏，避免泄露请求细节或秘钥片段。
     */
    public String resolveMessage(Throwable throwable) {
        String rawMessage = sanitizeMessage(throwable == null ? null : throwable.getMessage());
        if (throwable instanceof BizException bizException) {
            return switch (bizException.getCode()) {
                case ErrorCodes.CREDENTIAL_NOT_FOUND, ErrorCodes.CREDENTIAL_INVALID -> "Invalid or missing API key";
                case ErrorCodes.INVALID_MODEL, ErrorCodes.INVALID_PROVIDER, ErrorCodes.INVALID_REQUEST -> rawMessage;
                default -> "An unexpected error occurred";
            };
        }
        if (containsIgnoreCase(rawMessage, "api key") || containsIgnoreCase(rawMessage, "authorization")) {
            return "Invalid or missing API key";
        }
        if (containsIgnoreCase(rawMessage, "cancelled") || containsIgnoreCase(rawMessage, "canceled")) {
            return "Chat run cancelled";
        }
        if (containsIgnoreCase(rawMessage, "timeout") || containsIgnoreCase(rawMessage, "timed out")) {
            return "Request timed out";
        }
        return "An unexpected error occurred";
    }

    private String sanitizeMessage(String message) {
        return message == null || message.isBlank() ? "An unexpected error occurred" : credentialRedactor.redact(message);
    }

    private boolean containsIgnoreCase(String source, String token) {
        return source != null && source.toLowerCase(Locale.ROOT).contains(token.toLowerCase(Locale.ROOT));
    }
}
