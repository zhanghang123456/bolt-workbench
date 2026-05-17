package com.bolt.workbench.backend.modules.model.infrastructure.health;

import com.bolt.workbench.backend.modules.model.application.health.ProviderHealthRecorder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSignal;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSnapshot;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthStatus;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 内存被动健康记录器，先为 fallback/metrics 提供进程内最近调用事实。
 */
@Component("inMemoryProviderHealthRecorder")
public class InMemoryProviderHealthRecorder implements ProviderHealthRecorder {

    private final ConcurrentMap<HealthKey, MutableHealthState> states = new ConcurrentHashMap<>();

    @Override
    public void recordSuccess(ProviderHealthSignal signal) {
        ProviderHealthSignal safeSignal = requireSignal(signal);
        states.computeIfAbsent(HealthKey.from(safeSignal), ignored -> new MutableHealthState())
                .recordSuccess(safeSignal.getOccurredAt());
    }

    @Override
    public void recordFailure(ProviderHealthSignal signal) {
        ProviderHealthSignal safeSignal = requireSignal(signal);
        states.computeIfAbsent(HealthKey.from(safeSignal), ignored -> new MutableHealthState())
                .recordFailure(safeSignal);
    }

    @Override
    public ProviderHealthSnapshot snapshot(String provider, String model, ProviderRuntimeUseCase useCase) {
        HealthKey key = new HealthKey(normalize(provider), normalize(model), useCase);
        MutableHealthState state = states.get(key);
        if (state == null) {
            return ProviderHealthSnapshot.builder()
                    .provider(provider)
                    .model(model)
                    .useCase(useCase)
                    .status(ProviderHealthStatus.UNKNOWN)
                    .build();
        }
        return state.toSnapshot(provider, model, useCase);
    }

    /**
     * 信号字段先标准化，保证 provider/model 空值不会制造多套 key 形态。
     */
    private ProviderHealthSignal requireSignal(ProviderHealthSignal signal) {
        if (signal == null) {
            return ProviderHealthSignal.builder().build();
        }
        return signal;
    }

    private String normalize(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private record HealthKey(String provider, String model, ProviderRuntimeUseCase useCase) {

        /**
         * 从健康信号生成稳定 key，避免后续读取时大小写或空值导致错位。
         */
        private static HealthKey from(ProviderHealthSignal signal) {
            return new HealthKey(
                    normalizeKey(signal.getProvider()),
                    normalizeKey(signal.getModel()),
                    signal.getUseCase());
        }

        private static String normalizeKey(String value) {
            return value == null || value.isBlank() ? "unknown" : value;
        }
    }

    @RequiredArgsConstructor
    private static class MutableHealthState {
        private final AtomicLong successCount = new AtomicLong();
        private final AtomicLong failureCount = new AtomicLong();
        private volatile OffsetDateTime lastSuccessAt;
        private volatile OffsetDateTime lastFailureAt;
        private volatile com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory lastFailureCategory;

        /**
         * 成功信号只更新计数与时间，最近失败分类保留给诊断视图使用。
         */
        private void recordSuccess(OffsetDateTime occurredAt) {
            successCount.incrementAndGet();
            lastSuccessAt = occurredAt;
        }

        /**
         * 失败信号保留标准分类，后续 fallback 可直接复用该事实。
         */
        private void recordFailure(ProviderHealthSignal signal) {
            failureCount.incrementAndGet();
            lastFailureAt = signal.getOccurredAt();
            lastFailureCategory = signal.getFailureCategory();
        }

        private ProviderHealthSnapshot toSnapshot(String provider, String model, ProviderRuntimeUseCase useCase) {
            return ProviderHealthSnapshot.builder()
                    .provider(provider)
                    .model(model)
                    .useCase(useCase)
                    .status(resolveStatus())
                    .lastFailureCategory(lastFailureCategory)
                    .successCount(successCount.get())
                    .failureCount(failureCount.get())
                    .lastSuccessAt(lastSuccessAt)
                    .lastFailureAt(lastFailureAt)
                    .build();
        }

        private ProviderHealthStatus resolveStatus() {
            if (lastFailureAt == null && lastSuccessAt == null) {
                return ProviderHealthStatus.UNKNOWN;
            }
            if (lastFailureAt != null && (lastSuccessAt == null || lastFailureAt.isAfter(lastSuccessAt))) {
                return ProviderHealthStatus.DEGRADED;
            }
            return ProviderHealthStatus.HEALTHY;
        }

        @Override
        public int hashCode() {
            return Objects.hash(successCount, failureCount, lastSuccessAt, lastFailureAt, lastFailureCategory);
        }
    }
}
