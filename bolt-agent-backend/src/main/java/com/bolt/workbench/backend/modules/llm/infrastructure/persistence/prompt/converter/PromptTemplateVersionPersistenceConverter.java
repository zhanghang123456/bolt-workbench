package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptVersionStatus;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplateVersionPo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * PromptTemplateVersion 领域对象与 PO 转换器。
 */
@Component
@RequiredArgsConstructor
public class PromptTemplateVersionPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public PromptTemplateVersionPo toPo(PromptTemplateVersion version) {
        return PromptTemplateVersionPo.builder()
                .id(parseLong(version.getId()))
                .templateId(parseLong(version.getTemplateId() == null ? null : version.getTemplateId().value()))
                .versionNo(version.getVersionNo())
                .version(legacyVersion(version))
                .versionName(version.getVersionName())
                .content(version.getContent())
                .rendererType(version.getRendererType() == null ? null : version.getRendererType().name())
                .variableSchema(jsonColumnMapper.toJson(version.getVariableSchema()))
                .outputContract(jsonColumnMapper.toJson(version.getOutputContract()))
                .contentHash(version.getContentHash())
                .status(version.getStatus() == null ? null : version.getStatus().name())
                .changeNote(version.getChangeNote())
                .createdBy(version.getCreatedBy())
                .createdAt(version.getCreatedAt())
                .publishedAt(version.getPublishedAt())
                .archivedAt(version.getArchivedAt())
                .build();
    }

    public PromptTemplateVersion toDomain(PromptTemplateVersionPo po) {
        return PromptTemplateVersion.builder()
                .id(stringValue(po.getId()))
                .templateId(po.getTemplateId() == null ? null : PromptTemplateId.of(stringValue(po.getTemplateId())))
                .versionNo(po.getVersionNo() == null ? po.getVersion() : po.getVersionNo())
                .versionName(po.getVersionName())
                .content(po.getContent())
                .rendererType(enumValue(PromptRendererType.class, po.getRendererType()))
                .variableSchema(jsonColumnMapper.toMap(po.getVariableSchema()))
                .outputContract(jsonColumnMapper.toMap(po.getOutputContract()))
                .contentHash(po.getContentHash())
                .status(enumValue(PromptVersionStatus.class, po.getStatus()))
                .changeNote(po.getChangeNote())
                .createdBy(po.getCreatedBy())
                .createdAt(po.getCreatedAt())
                .publishedAt(po.getPublishedAt())
                .archivedAt(po.getArchivedAt())
                .build();
    }

    private Long parseLong(String value) {
        return value == null || value.isBlank() ? null : Long.parseLong(value);
    }

    /**
     * 旧迁移保留 version NOT NULL 列，写库时同步填充，避免本地已有库 seed 失败。
     */
    private Integer legacyVersion(PromptTemplateVersion version) {
        if (version.getVersionNo() != null) {
            return version.getVersionNo();
        }
        return 0;
    }

    private String stringValue(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    private <T extends Enum<T>> T enumValue(Class<T> enumType, String value) {
        return value == null || value.isBlank() ? null : Enum.valueOf(enumType, value);
    }
}
