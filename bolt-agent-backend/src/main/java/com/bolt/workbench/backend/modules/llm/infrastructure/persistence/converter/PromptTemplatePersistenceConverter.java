package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.entity.AgentPromptTemplatePo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.entity.AgentPromptTemplateVersionPo;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Prompt 模板持久化转换器，负责主表与版本表拼装。
 */
@Component
@RequiredArgsConstructor
public class PromptTemplatePersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public PromptTemplate toDomain(AgentPromptTemplatePo templatePo, AgentPromptTemplateVersionPo versionPo) {
        return new PromptTemplate(
                PromptTemplateId.of(templatePo.getTemplateKey()),
                PromptTemplateType.valueOf(templatePo.getType()),
                versionPo.getContent(),
                versionPo.getVersion() == null ? "unknown" : String.valueOf(versionPo.getVersion()));
    }

    public String metadataJson(Map<String, Object> metadata) {
        return jsonColumnMapper.toJson(metadata);
    }
}
