package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptRenderSnapshotPo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * PromptRenderSnapshot 领域对象与 PO 转换器。
 */
@Component
@RequiredArgsConstructor
public class PromptRenderSnapshotPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public PromptRenderSnapshotPo toPo(PromptRenderSnapshot snapshot) {
        return PromptRenderSnapshotPo.builder()
                .id(parseLong(snapshot.getId()))
                .runId(snapshot.getRunId())
                .conversationId(snapshot.getConversationId())
                .contextSnapshotId(snapshot.getContextSnapshotId())
                .templateKey(snapshot.getTemplateKey())
                .templateType(snapshot.getTemplateType() == null ? null : snapshot.getTemplateType().name())
                .templateId(parseLong(snapshot.getTemplateId() == null ? null : snapshot.getTemplateId().value()))
                .versionId(parseLong(snapshot.getVersionId()))
                .versionName(snapshot.getVersionName())
                .provider(snapshot.getProvider())
                .model(snapshot.getModel())
                .chatMode(snapshot.getChatMode())
                .contentHash(snapshot.getContentHash())
                .renderedContentHash(snapshot.getRenderedContentHash())
                .variablesJson(jsonColumnMapper.toJson(snapshot.getVariablesJson()))
                .metadataJson(jsonColumnMapper.toJson(snapshot.getMetadataJson()))
                .renderedContent(snapshot.getRenderedContent())
                .createdAt(snapshot.getCreatedAt())
                .build();
    }

    public PromptRenderSnapshot toDomain(PromptRenderSnapshotPo po) {
        return PromptRenderSnapshot.builder()
                .id(stringValue(po.getId()))
                .runId(po.getRunId())
                .conversationId(po.getConversationId())
                .contextSnapshotId(po.getContextSnapshotId())
                .templateKey(po.getTemplateKey())
                .templateType(enumValue(PromptTemplateType.class, po.getTemplateType()))
                .templateId(po.getTemplateId() == null ? null : PromptTemplateId.of(stringValue(po.getTemplateId())))
                .versionId(stringValue(po.getVersionId()))
                .versionName(po.getVersionName())
                .provider(po.getProvider())
                .model(po.getModel())
                .chatMode(po.getChatMode())
                .contentHash(po.getContentHash())
                .renderedContentHash(po.getRenderedContentHash())
                .variablesJson(jsonColumnMapper.toMap(po.getVariablesJson()))
                .metadataJson(jsonColumnMapper.toMap(po.getMetadataJson()))
                .renderedContent(po.getRenderedContent())
                .createdAt(po.getCreatedAt())
                .build();
    }

    private Long parseLong(String value) {
        return value == null || value.isBlank() ? null : Long.parseLong(value);
    }

    private String stringValue(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    private <T extends Enum<T>> T enumValue(Class<T> enumType, String value) {
        return value == null || value.isBlank() ? null : Enum.valueOf(enumType, value);
    }
}
