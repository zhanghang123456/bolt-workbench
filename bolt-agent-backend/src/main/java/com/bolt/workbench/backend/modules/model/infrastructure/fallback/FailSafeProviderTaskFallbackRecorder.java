package com.bolt.workbench.backend.modules.model.infrastructure.fallback;

import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecordCommand;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecorder;
import com.bolt.workbench.backend.modules.model.application.metrics.ProviderTaskFallbackMetricsRecorder;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackEvent;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackEventRepository;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 任务级 fallback 记录器，统一脱敏后写入仓储且自身失败不影响降级。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FailSafeProviderTaskFallbackRecorder implements ProviderTaskFallbackRecorder {

    private final ProviderTaskFallbackEventRepository providerTaskFallbackEventRepository;
    private final DbTimeProvider dbTimeProvider;
    private final CredentialRedactor credentialRedactor;
    private final ProviderTaskFallbackMetricsRecorder metricsRecorder;

    /**
     * 保存 fallback 终态事件，异常只记录安全摘要并吞掉。
     */
    @Override
    public void record(ProviderTaskFallbackRecordCommand command) {
        try {
            metricsRecorder.record(command);
            providerTaskFallbackEventRepository.save(ProviderTaskFallbackEvent.builder()
                    .traceId(command == null ? null : command.getTraceId())
                    .runId(command == null ? null : command.getRunId())
                    .conversationId(command == null ? null : command.getConversationId())
                    .useCase(command == null ? null : command.getUseCase())
                    .primaryProvider(command == null ? null : command.getPrimaryProvider())
                    .primaryModel(command == null ? null : command.getPrimaryModel())
                    .backupProvider(command == null ? null : command.getBackupProvider())
                    .backupModel(command == null ? null : command.getBackupModel())
                    .outcome(command == null ? null : command.getOutcome())
                    .failureCategory(command == null ? null : command.getFailureCategory())
                    .reason(safeText(command == null ? null : command.getReason()))
                    .occurredAt(dbTimeProvider.now())
                    .metadata(safeMetadata(command == null ? null : command.getMetadata()))
                    .build());
        } catch (RuntimeException exception) {
            log.warn("Provider task fallback audit failed: {}", exception.toString());
        }
    }

    private Map<String, Object> safeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            if (key != null && !isSensitiveKey(key)) {
                safe.put(key, safeValue(value));
            }
        });
        return Map.copyOf(safe);
    }

    private Object safeValue(Object value) {
        if (value instanceof String text) {
            return safeText(text);
        }
        if (value instanceof Number || value instanceof Boolean || value == null) {
            return value;
        }
        return safeText(String.valueOf(value));
    }

    private String safeText(String value) {
        String redacted = credentialRedactor.redact(value);
        return redacted == null || redacted.length() <= 512 ? redacted : redacted.substring(0, 512);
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
}
