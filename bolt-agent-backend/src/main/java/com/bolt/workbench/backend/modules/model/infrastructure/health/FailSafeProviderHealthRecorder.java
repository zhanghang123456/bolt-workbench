package com.bolt.workbench.backend.modules.model.infrastructure.health;

import com.bolt.workbench.backend.modules.model.application.health.ProviderHealthRecorder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSignal;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSnapshot;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;

/**
 * Provider 健康记录的防故障外壳，确保记录链路异常不会中断用户请求。
 */
@Slf4j
@Primary
@Component
public class FailSafeProviderHealthRecorder implements ProviderHealthRecorder {

    private final ProviderHealthRecorder delegate;

    public FailSafeProviderHealthRecorder(
            @Qualifier("inMemoryProviderHealthRecorder") ProviderHealthRecorder delegate) {
        this.delegate = delegate;
    }

    @Override
    public void recordSuccess(ProviderHealthSignal signal) {
        try {
            delegate.recordSuccess(signal);
        } catch (RuntimeException exception) {
            log.warn("Provider health success recording failed: {}", exception.toString());
        }
    }

    @Override
    public void recordFailure(ProviderHealthSignal signal) {
        try {
            delegate.recordFailure(signal);
        } catch (RuntimeException exception) {
            log.warn("Provider health failure recording failed: {}", exception.toString());
        }
    }

    @Override
    public ProviderHealthSnapshot snapshot(String provider, String model, ProviderRuntimeUseCase useCase) {
        try {
            return delegate.snapshot(provider, model, useCase);
        } catch (RuntimeException exception) {
            log.warn("Provider health snapshot query failed: {}", exception.toString());
            return ProviderHealthSnapshot.builder()
                    .provider(provider)
                    .model(model)
                    .useCase(useCase)
                    .status(ProviderHealthStatus.UNKNOWN)
                    .build();
        }
    }
}
