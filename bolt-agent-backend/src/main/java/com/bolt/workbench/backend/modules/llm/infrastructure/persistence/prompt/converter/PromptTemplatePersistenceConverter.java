package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplatePo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplateVersionPo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * PromptTemplate 与新版本化 PO 的转换器。
 */
@Component
@RequiredArgsConstructor
public class PromptTemplatePersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public PromptTemplate toDomain(PromptTemplatePo templatePo, PromptTemplateVersionPo versionPo) {
        String version = versionPo == null || versionPo.getVersionName() == null ? "unknown" : versionPo.getVersionName();
        String content = versionPo == null ? null : versionPo.getContent();
        String templateType = templatePo.getTemplateType() == null ? templatePo.getType() : templatePo.getTemplateType();
        return new PromptTemplate(
                PromptTemplateId.of(templatePo.getTemplateKey()),
                PromptTemplateType.valueOf(templateType),
                content,
                version);
    }

    public PromptTemplatePo toPo(PromptTemplate template, Long id) {
        return PromptTemplatePo.builder()
                .id(id)
                .templateKey(template.getId().value())
                .templateType(template.getType().name())
                .type(template.getType().name())
                .name(template.getId().value())
                .status("ACTIVE")
                .metadataJson(jsonColumnMapper.toJson(null))
                .build();
    }
}
