package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.persistence.support.ReactivePersistenceExecutor;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 默认 Prompt snapshot 应用服务。默认写入失败不阻断主链路；strict=true 时才抛出。
 */
@Slf4j
@RequiredArgsConstructor
public class DefaultPromptSnapshotApplicationService implements PromptSnapshotApplicationService {

    private final PromptProperties promptProperties;
    private final PromptRenderSnapshotRepository snapshotRepository;
    private final PromptVariableRedactor variableRedactor;
    private final PromptSnapshotMetadataBuilder metadataBuilder;
    private final ReactivePersistenceExecutor persistenceExecutor;

    @Override
    public PromptRenderSnapshot recordSnapshot(PromptRenderResult renderResult, PromptRenderContext context) {
        if (!promptProperties.getSnapshot().isEnabled()) {
            return null;
        }
        PromptRenderSnapshot snapshot = buildSnapshot(renderResult, context);
        if (promptProperties.getSnapshot().isStrict()) {
            return persistenceExecutor.execute(() -> snapshotRepository.save(snapshot)).block();
        }
        persistenceExecutor.execute(() -> snapshotRepository.save(snapshot))
                .doOnError(error -> log.warn("Prompt snapshot persistence failed: {}", error.getMessage()))
                .onErrorResume(error -> reactor.core.publisher.Mono.empty())
                .subscribe();
        return snapshot;
    }

    @Override
    public List<PromptRenderSnapshot> findByRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            return List.of();
        }
        return persistenceExecutor.execute(() -> snapshotRepository.findByRunId(runId)).blockOptional().orElse(List.of());
    }

    private PromptRenderSnapshot buildSnapshot(PromptRenderResult renderResult, PromptRenderContext context) {
        if (renderResult == null || renderResult.template() == null) {
            throw new BizException(ErrorCodes.PROMPT_SNAPSHOT_FAILED, "Prompt render result must not be null");
        }
        PromptTemplate template = renderResult.template();
        PromptTemplateVersion version = renderResult.version();
        return PromptRenderSnapshot.builder()
                .runId(context == null ? null : context.getRunId())
                .conversationId(context == null ? null : context.getConversationId())
                .contextSnapshotId(context == null ? null : context.getContextSnapshotId())
                .templateKey(template.getId() == null ? null : template.getId().value())
                .templateType(template.getType())
                .templateId(version == null ? template.getId() : version.getTemplateId())
                .versionId(version == null ? null : version.getId())
                .versionName(version == null ? template.getVersion() : version.getVersionName())
                .provider(context == null ? null : context.getProvider())
                .model(context == null ? null : context.getModel())
                .chatMode(context == null ? null : context.getChatMode())
                .contentHash(renderResult.contentHash())
                .renderedContentHash(renderResult.renderedContentHash())
                .variablesJson(variableRedactor.redact(renderResult.usedVariables()))
                .metadataJson(metadataBuilder.build(renderResult, context))
                .renderedContent(promptProperties.getSnapshot().isStoreRenderedContent() ? renderResult.renderedContent() : null)
                .createdAt(OffsetDateTime.now())
                .build();
    }
}
