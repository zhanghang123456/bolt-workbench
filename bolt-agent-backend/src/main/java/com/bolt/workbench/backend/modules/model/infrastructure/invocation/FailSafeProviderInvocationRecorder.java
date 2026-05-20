package com.bolt.workbench.backend.modules.model.infrastructure.invocation;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.application.health.ProviderFailureClassifier;
import com.bolt.workbench.backend.modules.model.application.health.ProviderHealthRecorder;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecorder;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationUsage;
import com.bolt.workbench.backend.modules.model.application.metrics.ProviderInvocationMetricsRecorder;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSignal;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocation;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationRepository;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Provider 调用审计记录器，统一写入审计表并同步产生被动健康信号。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FailSafeProviderInvocationRecorder implements ProviderInvocationRecorder {

    private static final int MAX_ERROR_MESSAGE_LENGTH = 1024;
    private static final int MAX_METADATA_STRING_LENGTH = 512;

    private final ProviderInvocationRepository providerInvocationRepository;
    private final ProviderFailureClassifier providerFailureClassifier;
    private final ProviderHealthRecorder providerHealthRecorder;
    private final DbTimeProvider dbTimeProvider;
    private final CredentialRedactor credentialRedactor;
    private final ProviderInvocationMetricsRecorder metricsRecorder;

    @Override
    public ProviderInvocationAttempt begin(ProviderInvocationRecordCommand command) {
        OffsetDateTime startedAt = dbTimeProvider.now();
        return ProviderInvocationAttempt.builder()
                .traceId(command == null ? null : command.getTraceId())
                .runId(command == null ? null : command.getRunId())
                .conversationId(command == null ? null : command.getConversationId())
                .useCase(command == null ? null : command.getUseCase())
                .provider(command == null ? null : command.getProvider())
                .model(command == null ? null : command.getModel())
                .startedAt(startedAt)
                .metadata(safeMetadata(command == null ? null : command.getMetadata()))
                .build();
    }

    @Override
    public void recordSuccess(ProviderInvocationAttempt attempt, ProviderInvocationUsage usage, Map<String, Object> metadata) {
        try {
            OffsetDateTime finishedAt = dbTimeProvider.now();
            ProviderInvocation safeInvocation = baseInvocation(attempt, finishedAt)
                    .status(ProviderInvocationStatus.COMPLETED)
                    .inputTokens(usage == null ? null : usage.getInputTokens())
                    .outputTokens(usage == null ? null : usage.getOutputTokens())
                    .totalTokens(usage == null ? null : usage.getTotalTokens())
                    .metadata(mergeMetadata(attempt == null ? null : attempt.getMetadata(), metadata))
                    .build();
            metricsRecorder.record(attempt, ProviderInvocationStatus.COMPLETED, null, Duration.ofMillis(safeInvocation.getLatencyMs()));
            providerInvocationRepository.save(safeInvocation);
            recordHealthSuccess(attempt, finishedAt);
        } catch (RuntimeException exception) {
            log.warn("Provider invocation success audit failed: {}", exception.toString());
        }
    }

    @Override
    public void recordFailure(ProviderInvocationAttempt attempt, Throwable error) {
        try {
            OffsetDateTime finishedAt = dbTimeProvider.now();
            ProviderFailureCategory category = providerFailureClassifier.classify(error);
            ProviderInvocation safeInvocation = baseInvocation(attempt, finishedAt)
                    .status(ProviderInvocationStatus.FAILED)
                    .failureCategory(category)
                    .errorCode(errorCode(error))
                    .errorMessage(safeErrorMessage(error))
                    .metadata(attempt == null ? Map.of() : attempt.getMetadata())
                    .build();
            metricsRecorder.record(attempt, ProviderInvocationStatus.FAILED, category, Duration.ofMillis(safeInvocation.getLatencyMs()));
            providerInvocationRepository.save(safeInvocation);
            recordHealthFailure(attempt, category, finishedAt);
        } catch (RuntimeException exception) {
            log.warn("Provider invocation failure audit failed: {}", exception.toString());
        }
    }

    /**
     * 审计基础字段统一从 attempt 提取，避免记录 prompt、文件正文或 credential。
     */
    private ProviderInvocation.ProviderInvocationBuilder baseInvocation(ProviderInvocationAttempt attempt, OffsetDateTime finishedAt) {
        OffsetDateTime startedAt = attempt == null || attempt.getStartedAt() == null ? finishedAt : attempt.getStartedAt();
        return ProviderInvocation.builder()
                .traceId(attempt == null ? null : attempt.getTraceId())
                .runId(attempt == null ? null : attempt.getRunId())
                .conversationId(attempt == null ? null : attempt.getConversationId())
                .useCase(attempt == null ? null : attempt.getUseCase())
                .provider(attempt == null ? null : attempt.getProvider())
                .model(attempt == null ? null : attempt.getModel())
                .startedAt(startedAt)
                .finishedAt(finishedAt)
                .latencyMs(Math.max(0L, Duration.between(startedAt, finishedAt).toMillis()));
    }

    private void recordHealthSuccess(ProviderInvocationAttempt attempt, OffsetDateTime occurredAt) {
        providerHealthRecorder.recordSuccess(ProviderHealthSignal.builder()
                .provider(attempt == null ? null : attempt.getProvider())
                .model(attempt == null ? null : attempt.getModel())
                .useCase(attempt == null ? null : attempt.getUseCase())
                .occurredAt(occurredAt)
                .build());
    }

    private void recordHealthFailure(ProviderInvocationAttempt attempt, ProviderFailureCategory category, OffsetDateTime occurredAt) {
        providerHealthRecorder.recordFailure(ProviderHealthSignal.builder()
                .provider(attempt == null ? null : attempt.getProvider())
                .model(attempt == null ? null : attempt.getModel())
                .useCase(attempt == null ? null : attempt.getUseCase())
                .failureCategory(category)
                .occurredAt(occurredAt)
                .build());
    }

    /**
     * errorCode 只保存稳定错误码或异常类名，不保存 provider 原始 body。
     */
    private String errorCode(Throwable error) {
        if (error instanceof BizException bizException) {
            return truncate(bizException.getCode(), 128);
        }
        return truncate(error == null ? null : error.getClass().getSimpleName(), 128);
    }

    private String safeErrorMessage(Throwable error) {
        return truncate(credentialRedactor.redact(error == null ? null : error.getMessage()), MAX_ERROR_MESSAGE_LENGTH);
    }

    private Map<String, Object> mergeMetadata(Map<String, Object> left, Map<String, Object> right) {
        Map<String, Object> merged = new LinkedHashMap<>();
        if (left != null) {
            merged.putAll(safeMetadata(left));
        }
        if (right != null) {
            merged.putAll(safeMetadata(right));
        }
        return Map.copyOf(merged);
    }

    /**
     * metadata 递归脱敏敏感键和值，禁止 key/token/secret/cookie 原文入库。
     */
    private Map<String, Object> safeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            if (key == null || isSensitiveKey(key)) {
                return;
            }
            Object safeValue = safeValue(value);
            if (safeValue != null) {
                safe.put(key, safeValue);
            }
        });
        return Map.copyOf(safe);
    }

    private Object safeValue(Object value) {
        if (value instanceof String text) {
            return truncate(credentialRedactor.redact(text), MAX_METADATA_STRING_LENGTH);
        }
        if (value instanceof Number || value instanceof Boolean || value == null) {
            return value;
        }
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> nested = new LinkedHashMap<>();
            map.forEach((key, nestedValue) -> {
                if (key == null) {
                    return;
                }
                String stringKey = String.valueOf(key);
                Object safeNestedValue = safeValue(nestedValue);
                if (!isSensitiveKey(stringKey) && safeNestedValue != null) {
                    nested.put(stringKey, safeNestedValue);
                }
            });
            return Map.copyOf(nested);
        }
        return truncate(credentialRedactor.redact(String.valueOf(value)), MAX_METADATA_STRING_LENGTH);
    }

    private boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(Locale.ROOT);
        return normalized.contains("apikey")
                || normalized.contains("api_key")
                || normalized.contains("authorization")
                || normalized.contains("token")
                || normalized.contains("secret")
                || normalized.contains("cookie")
                || normalized.equals("key");
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
