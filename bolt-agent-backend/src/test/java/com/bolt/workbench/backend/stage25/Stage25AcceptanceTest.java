package com.bolt.workbench.backend.stage25;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.api.dto.response.ModelsResponseDto;
import com.bolt.workbench.backend.modules.model.api.mapper.ModelApiMapper;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackProperties;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.metrics.ProviderTaskFallbackMetricsRecorder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelDiscoveryResult;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackEvent;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.bolt.workbench.backend.modules.model.infrastructure.fallback.FailSafeProviderTaskFallbackRecorder;
import com.bolt.workbench.backend.modules.model.infrastructure.fallback.InMemoryProviderTaskFallbackEventRepository;
import com.bolt.workbench.backend.modules.model.infrastructure.health.DefaultProviderFailureClassifier;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class Stage25AcceptanceTest {

    /**
     * 阶段验收矩阵固定四类 UseCase 的主路径、备用路径与最终降级 outcome 可被审计查询。
     */
    @Test
    void shouldRecordObservableFallbackOutcomesForStageUseCases() {
        InMemoryProviderTaskFallbackEventRepository repository = new InMemoryProviderTaskFallbackEventRepository();
        ProviderTaskFallbackService service = fallbackService(repository);
        RequestContext requestContext = new RequestContext("trace-stage", "run-stage", "conversation-stage", null, null, Map.of(), Map.of());
        ProviderRuntimeProfile primary = ProviderRuntimeProfile.builder().provider("OpenAI").model("gpt-4o").build();
        ModelSelection requested = new ModelSelection("OpenAI", "gpt-4o");
        ModelSelection backup = new ModelSelection("Anthropic", "claude-sonnet");

        record(service, requestContext, ProviderRuntimeUseCase.PROMPT_ENHANCE, primary, requested, backup, ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED);
        record(service, requestContext, ProviderRuntimeUseCase.PROMPT_ENHANCE, primary, requested, backup, ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED);
        record(service, requestContext, ProviderRuntimeUseCase.PROMPT_ENHANCE, primary, requested, backup, ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT);
        record(service, requestContext, ProviderRuntimeUseCase.CONTEXT_SUMMARY, primary, requested, backup, ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED);
        record(service, requestContext, ProviderRuntimeUseCase.CONTEXT_SUMMARY, primary, requested, backup, ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED);
        record(service, requestContext, ProviderRuntimeUseCase.CONTEXT_SUMMARY, primary, requested, backup, ProviderTaskFallbackOutcome.SUMMARY_SKIPPED);
        record(service, requestContext, ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION, primary, requested, backup, ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED);
        record(service, requestContext, ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION, primary, requested, backup, ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED);
        record(service, requestContext, ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION, primary, requested, backup, ProviderTaskFallbackOutcome.HEURISTIC_FILE_SELECTION_USED);
        record(service, requestContext, ProviderRuntimeUseCase.MODEL_CATALOG_LOAD, primary, requested, null, ProviderTaskFallbackOutcome.PG_SNAPSHOT_USED);
        record(service, requestContext, ProviderRuntimeUseCase.MODEL_CATALOG_LOAD, primary, requested, null, ProviderTaskFallbackOutcome.STATIC_CATALOG_USED);

        assertThat(repository.findByUseCase(ProviderRuntimeUseCase.PROMPT_ENHANCE))
                .extracting(ProviderTaskFallbackEvent::getOutcome)
                .containsExactly(
                        ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED,
                        ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED,
                        ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT);
        assertThat(repository.findByUseCase(ProviderRuntimeUseCase.CONTEXT_SUMMARY))
                .extracting(ProviderTaskFallbackEvent::getOutcome)
                .containsExactly(
                        ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED,
                        ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED,
                        ProviderTaskFallbackOutcome.SUMMARY_SKIPPED);
        assertThat(repository.findByUseCase(ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION))
                .extracting(ProviderTaskFallbackEvent::getOutcome)
                .containsExactly(
                        ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED,
                        ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED,
                        ProviderTaskFallbackOutcome.HEURISTIC_FILE_SELECTION_USED);
        assertThat(repository.findByUseCase(ProviderRuntimeUseCase.MODEL_CATALOG_LOAD))
                .extracting(ProviderTaskFallbackEvent::getOutcome)
                .containsExactly(
                        ProviderTaskFallbackOutcome.PG_SNAPSHOT_USED,
                        ProviderTaskFallbackOutcome.STATIC_CATALOG_USED);
        assertThat(repository.findByTraceId("trace-stage").toString()).doesNotContain("sk-live-secret", "Authorization");
    }

    /**
     * `/api/models` DTO 仍保留 legacy 顶层结构，目录来源只作为 additive discovery/status 字段输出。
     */
    @Test
    void shouldKeepModelsResponseShapeAndExposeCatalogSource() throws Exception {
        ModelInfo model = new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 16384);
        ProviderInfo provider = new ProviderInfo("OpenAI", List.of(model), "https://platform.openai.com/api-keys", "Get API Key", "openai");
        ModelListResult result = new ModelListResult(
                List.of(model),
                List.of(provider),
                provider,
                Map.of(),
                Map.of(),
                Map.of("OpenAI", ModelDiscoveryResult.succeeded(
                        "OpenAI",
                        ModelDiscoveryMode.CREDENTIAL_REQUIRED,
                        true,
                        com.bolt.workbench.backend.modules.model.application.discovery.ModelCatalogLoadSource.PG_SNAPSHOT,
                        List.of(model))));

        ModelsResponseDto dto = ModelApiMapper.toModelsResponseDto(result);
        String json = new ObjectMapper().writeValueAsString(dto);

        assertThat(json).startsWith("{\"modelList\":");
        assertThat(json).contains("\"providers\"", "\"defaultProvider\"", "\"providerDiscovery\"");
        assertThat(json).contains("\"source\":\"PG_SNAPSHOT\"");
        assertThat(json).doesNotContain("apiKey", "Authorization", "sk-live-secret");
    }

    private ProviderTaskFallbackService fallbackService(InMemoryProviderTaskFallbackEventRepository repository) {
        DbTimeProvider timeProvider = () -> OffsetDateTime.parse("2026-05-17T00:00:00Z");
        return new ProviderTaskFallbackService(
                new ProviderTaskFallbackProperties(),
                new DefaultProviderFailureClassifier(),
                new FailSafeProviderTaskFallbackRecorder(
                        repository,
                        timeProvider,
                        new CredentialRedactor(),
                        new ProviderTaskFallbackMetricsRecorder(new SimpleMeterRegistry())));
    }

    private void record(
            ProviderTaskFallbackService service,
            RequestContext requestContext,
            ProviderRuntimeUseCase useCase,
            ProviderRuntimeProfile primary,
            ModelSelection requested,
            ModelSelection backup,
            ProviderTaskFallbackOutcome outcome) {
        service.recordOutcome(
                requestContext,
                useCase,
                primary,
                requested,
                requested.getProvider(),
                backup,
                outcome,
                ProviderFailureCategory.UNKNOWN,
                "stage-acceptance",
                Map.of("apiKey", "sk-live-secret", "safe", "ok"));
    }
}
