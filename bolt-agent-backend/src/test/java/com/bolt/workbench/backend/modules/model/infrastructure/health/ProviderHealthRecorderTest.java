package com.bolt.workbench.backend.modules.model.infrastructure.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.bolt.workbench.backend.modules.model.application.health.ProviderHealthRecorder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSignal;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthStatus;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;

class ProviderHealthRecorderTest {

    @Test
    void shouldKeepPassiveHealthSnapshot() {
        InMemoryProviderHealthRecorder recorder = new InMemoryProviderHealthRecorder();
        OffsetDateTime successAt = OffsetDateTime.parse("2026-05-16T10:00:00Z");
        OffsetDateTime failureAt = OffsetDateTime.parse("2026-05-16T10:01:00Z");

        recorder.recordSuccess(signal(successAt, null));
        recorder.recordFailure(signal(failureAt, ProviderFailureCategory.TIMEOUT));

        var snapshot = recorder.snapshot("OpenAI", "gpt-4o", ProviderRuntimeUseCase.LLM_CALL);
        assertThat(snapshot.getStatus()).isEqualTo(ProviderHealthStatus.DEGRADED);
        assertThat(snapshot.getSuccessCount()).isEqualTo(1);
        assertThat(snapshot.getFailureCount()).isEqualTo(1);
        assertThat(snapshot.getLastFailureCategory()).isEqualTo(ProviderFailureCategory.TIMEOUT);
    }

    @Test
    void shouldNotPropagateDelegateRecorderFailure() {
        ProviderHealthRecorder throwingDelegate = new ProviderHealthRecorder() {
            @Override
            public void recordSuccess(ProviderHealthSignal signal) {
                throw new IllegalStateException("store failed");
            }

            @Override
            public void recordFailure(ProviderHealthSignal signal) {
                throw new IllegalStateException("store failed");
            }

            @Override
            public com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSnapshot snapshot(
                    String provider,
                    String model,
                    ProviderRuntimeUseCase useCase) {
                throw new IllegalStateException("store failed");
            }
        };
        FailSafeProviderHealthRecorder recorder = new FailSafeProviderHealthRecorder(throwingDelegate);

        assertThatCode(() -> recorder.recordSuccess(signal(OffsetDateTime.parse("2026-05-16T10:00:00Z"), null)))
                .doesNotThrowAnyException();
        assertThat(recorder.snapshot("OpenAI", "gpt-4o", ProviderRuntimeUseCase.LLM_CALL).getStatus())
                .isEqualTo(ProviderHealthStatus.UNKNOWN);
    }

    private ProviderHealthSignal signal(OffsetDateTime occurredAt, ProviderFailureCategory category) {
        return ProviderHealthSignal.builder()
                .provider("OpenAI")
                .model("gpt-4o")
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .occurredAt(occurredAt)
                .failureCategory(category)
                .build();
    }
}
