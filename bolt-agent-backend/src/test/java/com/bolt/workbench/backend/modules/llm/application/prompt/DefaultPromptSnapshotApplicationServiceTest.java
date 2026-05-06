package com.bolt.workbench.backend.modules.llm.application.prompt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.bolt.workbench.backend.infrastructure.persistence.support.ReactivePersistenceExecutor;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefaultPromptSnapshotApplicationServiceTest {

    private static final PromptTemplateId TEMPLATE_ID = PromptTemplateId.of("1001");
    private final PromptProperties properties = new PromptProperties();
    private final FakeSnapshotRepository repository = new FakeSnapshotRepository();
    private final DefaultPromptVariableRedactor redactor = new DefaultPromptVariableRedactor(properties);
    private final DefaultPromptSnapshotApplicationService service = new DefaultPromptSnapshotApplicationService(
            properties,
            repository,
            redactor,
            new PromptSnapshotMetadataBuilder(),
            new ReactivePersistenceExecutor());

    @Test
    void shouldNotStoreRenderedContentByDefault() {
        properties.getSnapshot().setStrict(true);

        PromptRenderSnapshot snapshot = service.recordSnapshot(renderResult(Map.of("message", "hello")), context("run-1"));

        assertThat(snapshot.getRenderedContent()).isNull();
        assertThat(snapshot.getRenderedContentHash()).isEqualTo("rendered-hash");
        assertThat(repository.saved).hasSize(1);
    }

    @Test
    void shouldRedactSensitiveVariables() {
        properties.getSnapshot().setStrict(true);

        PromptRenderSnapshot snapshot = service.recordSnapshot(renderResult(Map.of("apiKey", "secret-value", "message", "hello")), context("run-1"));

        assertThat(snapshot.getVariablesJson()).containsEntry("apiKey", "[REDACTED]");
        assertThat(snapshot.getVariablesJson()).containsEntry("message", "hello");
    }

    @Test
    void shouldTruncateLongVariableValue() {
        properties.getSnapshot().setStrict(true);
        properties.getSnapshot().setMaxVariableValueLength(4);

        PromptRenderSnapshot snapshot = service.recordSnapshot(renderResult(Map.of("message", "123456789")), context("run-1"));

        assertThat(snapshot.getVariablesJson()).containsEntry("message", "1234...[TRUNCATED]");
    }

    @Test
    void shouldNotBlockWhenRepositoryFailsAndStrictDisabled() {
        repository.fail = true;
        properties.getSnapshot().setStrict(false);

        assertThatCode(() -> service.recordSnapshot(renderResult(Map.of("message", "hello")), context("run-1")))
                .doesNotThrowAnyException();
    }

    @Test
    void shouldQuerySnapshotsByRunId() {
        properties.getSnapshot().setStrict(true);
        service.recordSnapshot(renderResult(Map.of("message", "hello")), context("run-1"));
        service.recordSnapshot(renderResult(Map.of("message", "world")), context("run-2"));

        List<PromptRenderSnapshot> rows = service.findByRunId("run-1");

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getRunId()).isEqualTo("run-1");
    }

    private PromptRenderContext context(String runId) {
        return PromptRenderContext.builder()
                .traceId("trace-1")
                .runId(runId)
                .conversationId("conversation-1")
                .contextSnapshotId("ctx-1")
                .provider("openai")
                .model("gpt-4o")
                .chatMode("build")
                .locale("zh-CN")
                .environment("test")
                .metadata(Map.of("caller", "test"))
                .build();
    }

    private PromptRenderResult renderResult(Map<String, Object> variables) {
        PromptTemplate template = new PromptTemplate(PromptTemplateId.of("test.template"), PromptTemplateType.SYSTEM, "content", "v1");
        PromptTemplateVersion version = PromptTemplateVersion.builder()
                .id("2001")
                .templateId(TEMPLATE_ID)
                .versionNo(1)
                .versionName("v1")
                .content("content")
                .contentHash("content-hash")
                .status(PromptVersionStatus.PUBLISHED)
                .build();
        PromptResolutionResult resolution = PromptResolutionResult.builder()
                .template(template)
                .version(version)
                .source(PromptResolutionSource.DATABASE)
                .build();
        return PromptRenderResult.builder()
                .template(template)
                .version(version)
                .renderedContent("rendered-content")
                .contentHash("content-hash")
                .renderedContentHash("rendered-hash")
                .usedVariables(variables)
                .resolution(resolution)
                .build();
    }

    private static class FakeSnapshotRepository implements PromptRenderSnapshotRepository {
        private final List<PromptRenderSnapshot> saved = new ArrayList<>();
        private boolean fail;

        @Override
        public PromptRenderSnapshot save(PromptRenderSnapshot snapshot) {
            if (fail) {
                throw new IllegalStateException("db down");
            }
            if (snapshot.getId() == null) {
                snapshot.setId(String.valueOf(saved.size() + 1));
            }
            saved.add(snapshot);
            return snapshot;
        }

        @Override
        public Optional<PromptRenderSnapshot> findById(String id) {
            return saved.stream().filter(snapshot -> id.equals(snapshot.getId())).findFirst();
        }

        @Override
        public List<PromptRenderSnapshot> findByRunId(String runId) {
            return saved.stream().filter(snapshot -> runId.equals(snapshot.getRunId())).toList();
        }
    }
}
