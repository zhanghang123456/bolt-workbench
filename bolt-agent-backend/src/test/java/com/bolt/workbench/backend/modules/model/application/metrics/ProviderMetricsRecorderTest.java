package com.bolt.workbench.backend.modules.model.application.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationStatus;
import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ProviderMetricsRecorderTest {

    /**
     * Provider invocation count/latency 指标只写入允许 tag，不携带 trace/run/prompt/credential。
     */
    @Test
    void shouldRecordProviderInvocationCountAndLatencyWithSafeTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ProviderInvocationMetricsRecorder recorder = new ProviderInvocationMetricsRecorder(registry);

        recorder.record(ProviderInvocationAttempt.builder()
                        .useCase(ProviderRuntimeUseCase.LLM_CALL)
                        .provider("OpenAI")
                        .model("gpt-4o")
                        .metadata("apiKey", "sk-live-secret")
                        .build(),
                ProviderInvocationStatus.COMPLETED,
                null,
                Duration.ofMillis(42));

        assertThat(registry.find("bolt.provider.invocation.count").counter().count()).isEqualTo(1.0);
        assertThat(registry.find("bolt.provider.invocation.latency").timer().count()).isEqualTo(1);
        registry.getMeters().stream().map(Meter::getId).forEach(CredentialLeakageAssertionSupport::assertNoCredentialLeakage);
    }

    /**
     * Task fallback 与 Context degradation 指标按 useCase/outcome/category 聚合，避免高基数字段进入 tag。
     */
    @Test
    void shouldRecordTaskFallbackAndContextDegradationCountWithSafeTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ProviderTaskFallbackMetricsRecorder recorder = new ProviderTaskFallbackMetricsRecorder(registry);

        recorder.record(ProviderTaskFallbackRecordCommand.builder()
                .useCase(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION)
                .primaryProvider("OpenAI")
                .primaryModel("gpt-4o")
                .outcome(ProviderTaskFallbackOutcome.HEURISTIC_FILE_SELECTION_USED)
                .failureCategory(ProviderFailureCategory.TIMEOUT)
                .metadata("authorization", "Bearer sk-live-secret")
                .build());

        assertThat(registry.find("bolt.provider.task_fallback.count").counter().count()).isEqualTo(1.0);
        assertThat(registry.find("bolt.context.degradation.count").counter().count()).isEqualTo(1.0);
        registry.getMeters().stream().map(Meter::getId).forEach(CredentialLeakageAssertionSupport::assertNoCredentialLeakage);
    }

    /**
     * Model catalog load 指标覆盖 count/latency，并把降级来源放入 source tag。
     */
    @Test
    void shouldRecordModelCatalogLoadCountAndLatency() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        ModelCatalogLoadMetricsRecorder recorder = new ModelCatalogLoadMetricsRecorder(registry);

        recorder.record("OpenAI", com.bolt.workbench.backend.modules.model.application.discovery.ModelCatalogLoadSource.PG_SNAPSHOT, "COMPLETED", Duration.ofMillis(7));

        assertThat(registry.find("bolt.model_catalog.load.count").counter().count()).isEqualTo(1.0);
        assertThat(registry.find("bolt.model_catalog.load.latency").timer().count()).isEqualTo(1);
        assertThat(registry.find("bolt.model_catalog.load.count").counter().getId().getTag("source")).isEqualTo("PG_SNAPSHOT");
        registry.getMeters().stream().map(Meter::getId).forEach(CredentialLeakageAssertionSupport::assertNoCredentialLeakage);
    }

    /**
     * metrics 底层失败时 recorder 必须吞掉异常，不能改变业务主流程。
     */
    @Test
    void shouldKeepMetricsRecorderFailSafe() {
        ProviderInvocationMetricsRecorder recorder = new ProviderInvocationMetricsRecorder(null);

        assertThatCode(() -> recorder.record(
                ProviderInvocationAttempt.builder().useCase(ProviderRuntimeUseCase.LLM_CALL).provider("OpenAI").model("gpt-4o").build(),
                ProviderInvocationStatus.FAILED,
                ProviderFailureCategory.UNKNOWN,
                Duration.ofMillis(1))).doesNotThrowAnyException();
    }
}
