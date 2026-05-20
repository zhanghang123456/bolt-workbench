package com.bolt.workbench.backend.modules.model.infrastructure.invocation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.application.health.ProviderHealthRecorder;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationUsage;
import com.bolt.workbench.backend.modules.model.application.metrics.ProviderInvocationMetricsRecorder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSignal;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSnapshot;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocation;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationRepository;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.bolt.workbench.backend.modules.model.infrastructure.health.DefaultProviderFailureClassifier;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;

class FailSafeProviderInvocationRecorderTest {

    @Test
    void shouldRecordCompletedInvocationWithUsageAndSanitizedMetadata() {
        CapturingInvocationRepository repository = new CapturingInvocationRepository();
        CapturingHealthRecorder healthRecorder = new CapturingHealthRecorder();
        FailSafeProviderInvocationRecorder recorder = recorder(repository, healthRecorder);

        var attempt = recorder.begin(ProviderInvocationRecordCommand.builder()
                .traceId("trace-1")
                .runId("run-1")
                .conversationId("conversation-1")
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .provider("OpenAI")
                .model("gpt-4o")
                .metadata("apiKey", "sk-live-secret")
                .metadata("profileId", "profile-1")
                .build());
        recorder.recordSuccess(
                attempt,
                ProviderInvocationUsage.builder().inputTokens(1).outputTokens(2).totalTokens(3).build(),
                Map.of("id", "resp-1", "authorization", "Bearer sk-live-secret"));

        ProviderInvocation saved = repository.saved.getFirst();
        assertThat(saved.getStatus()).isEqualTo(ProviderInvocationStatus.COMPLETED);
        assertThat(saved.getLatencyMs()).isEqualTo(1000L);
        assertThat(saved.getTotalTokens()).isEqualTo(3);
        assertThat(saved.getMetadata()).containsEntry("profileId", "profile-1").containsEntry("id", "resp-1");
        assertThat(saved.getMetadata()).doesNotContainKeys("apiKey", "authorization");
        assertThat(healthRecorder.successSignals).hasSize(1);
    }

    @Test
    void shouldRecordFailedInvocationAndKeepRecorderFailSafe() {
        CapturingInvocationRepository repository = new CapturingInvocationRepository();
        CapturingHealthRecorder healthRecorder = new CapturingHealthRecorder();
        FailSafeProviderInvocationRecorder recorder = recorder(repository, healthRecorder);
        var attempt = recorder.begin(ProviderInvocationRecordCommand.builder()
                .useCase(ProviderRuntimeUseCase.CONTEXT_SUMMARY)
                .provider("OpenAI")
                .model("gpt-4o")
                .build());

        recorder.recordFailure(attempt, new IllegalStateException("HTTP 503 body sk-live-secret"));

        ProviderInvocation saved = repository.saved.getFirst();
        assertThat(saved.getStatus()).isEqualTo(ProviderInvocationStatus.FAILED);
        assertThat(saved.getFailureCategory()).isEqualTo(ProviderFailureCategory.PROVIDER_5XX);
        assertThat(saved.getErrorMessage()).doesNotContain("sk-live-secret");
        assertThat(healthRecorder.failureSignals.getFirst().getFailureCategory()).isEqualTo(ProviderFailureCategory.PROVIDER_5XX);

        FailSafeProviderInvocationRecorder failingRecorder = recorder(new ThrowingInvocationRepository(), healthRecorder);
        assertThatCode(() -> failingRecorder.recordFailure(attempt, new RuntimeException("boom")))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldIgnoreNullMetadataValuesBeforeCopyingImmutableMaps() {
        CapturingInvocationRepository repository = new CapturingInvocationRepository();
        CapturingHealthRecorder healthRecorder = new CapturingHealthRecorder();
        FailSafeProviderInvocationRecorder recorder = recorder(repository, healthRecorder);
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("kept", "value");
        nested.put("empty", null);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("profileId", null);
        metadata.put("nested", nested);
        metadata.put("model", "gemini-2.5-flash");

        var attempt = recorder.begin(ProviderInvocationRecordCommand.builder()
                .useCase(ProviderRuntimeUseCase.LLM_CALL)
                .provider("Google")
                .model("gemini-2.5-flash")
                .metadata(metadata)
                .build());
        recorder.recordSuccess(attempt, null, Map.of("id", "resp-1"));

        ProviderInvocation saved = repository.saved.getFirst();
        assertThat(attempt.getMetadata()).containsEntry("model", "gemini-2.5-flash").doesNotContainKey("profileId");
        assertThat(saved.getMetadata()).containsEntry("id", "resp-1").doesNotContainKey("profileId");
        assertThat(saved.getMetadata().get("nested").toString()).contains("kept=value").doesNotContain("empty");
    }

    private FailSafeProviderInvocationRecorder recorder(
            ProviderInvocationRepository repository,
            ProviderHealthRecorder healthRecorder) {
        return new FailSafeProviderInvocationRecorder(
                repository,
                new DefaultProviderFailureClassifier(),
                healthRecorder,
                new IncrementingTimeProvider(),
                new CredentialRedactor(),
                new ProviderInvocationMetricsRecorder(new SimpleMeterRegistry()));
    }

    private static class IncrementingTimeProvider implements DbTimeProvider {
        private OffsetDateTime next = OffsetDateTime.parse("2026-05-16T10:00:00Z");

        @Override
        public OffsetDateTime now() {
            OffsetDateTime current = next;
            next = next.plusSeconds(1);
            return current;
        }
    }

    private static class CapturingInvocationRepository implements ProviderInvocationRepository {
        private final List<ProviderInvocation> saved = new ArrayList<>();

        @Override
        public ProviderInvocation save(ProviderInvocation invocation) {
            saved.add(invocation);
            return invocation;
        }

        @Override
        public Optional<ProviderInvocation> findById(com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationId id) {
            return Optional.empty();
        }

        @Override
        public List<ProviderInvocation> findByTraceId(String traceId) {
            return saved;
        }
    }

    private static class ThrowingInvocationRepository extends CapturingInvocationRepository {
        @Override
        public ProviderInvocation save(ProviderInvocation invocation) {
            throw new IllegalStateException("db failed");
        }
    }

    private static class CapturingHealthRecorder implements ProviderHealthRecorder {
        private final List<ProviderHealthSignal> successSignals = new ArrayList<>();
        private final List<ProviderHealthSignal> failureSignals = new ArrayList<>();

        @Override
        public void recordSuccess(ProviderHealthSignal signal) {
            successSignals.add(signal);
        }

        @Override
        public void recordFailure(ProviderHealthSignal signal) {
            failureSignals.add(signal);
        }

        @Override
        public ProviderHealthSnapshot snapshot(String provider, String model, ProviderRuntimeUseCase useCase) {
            return null;
        }
    }
}
