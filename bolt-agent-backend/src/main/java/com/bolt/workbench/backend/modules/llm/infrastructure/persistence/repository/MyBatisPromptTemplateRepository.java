package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.converter.PromptTemplatePersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.entity.AgentPromptTemplatePo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.entity.AgentPromptTemplateVersionPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.mapper.AgentPromptTemplateMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.mapper.AgentPromptTemplateVersionMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * PromptTemplate 的 MyBatis-Flex 持久化实现，读取默认激活版本内容。
 */
@RequiredArgsConstructor
public class MyBatisPromptTemplateRepository implements PromptTemplateRepository {

    private final AgentPromptTemplateMapper templateMapper;
    private final AgentPromptTemplateVersionMapper versionMapper;
    private final PromptTemplatePersistenceConverter converter;

    @Override
    public Optional<PromptTemplate> findById(PromptTemplateId id) {
        try {
            AgentPromptTemplatePo templatePo = templateMapper.selectOneByMap(Map.of("template_key", id.value(), "status", "ACTIVE"));
            if (templatePo == null) {
                return Optional.empty();
            }
            List<AgentPromptTemplateVersionPo> defaultVersions =
                    versionMapper.selectListByMap(Map.of("template_id", templatePo.getId(), "is_default", true));
            if (defaultVersions.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(converter.toDomain(templatePo, defaultVersions.get(0)));
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt template", ex);
        }
    }
}
