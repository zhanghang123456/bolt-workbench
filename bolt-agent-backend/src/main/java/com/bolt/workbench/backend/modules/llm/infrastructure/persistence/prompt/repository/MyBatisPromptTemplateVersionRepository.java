package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersionRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptTemplateVersionPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplateVersionPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateVersionMapper;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * PromptTemplateVersion 的 MyBatis-Flex 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisPromptTemplateVersionRepository implements PromptTemplateVersionRepository {

    private final PromptTemplateVersionMapper versionMapper;
    private final PromptTemplateVersionPersistenceConverter converter;
    private final IdGenerator idGenerator;

    @Override
    public PromptTemplateVersion save(PromptTemplateVersion version) {
        try {
            if (version.getId() == null || version.getId().isBlank()) {
                version.setId(String.valueOf(idGenerator.nextId()));
            }
            if (version.getCreatedAt() == null) {
                version.setCreatedAt(OffsetDateTime.now());
            }
            PromptTemplateVersionPo po = converter.toPo(version);
            if (versionMapper.selectOneById(po.getId()) == null) {
                versionMapper.insert(po);
            } else {
                versionMapper.update(po);
            }
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save prompt template version", ex);
        }
    }

    @Override
    public Optional<PromptTemplateVersion> findById(String id) {
        try {
            PromptTemplateVersionPo po = versionMapper.selectOneById(Long.parseLong(id));
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt template version", ex);
        }
    }

    @Override
    public List<PromptTemplateVersion> findByTemplateId(PromptTemplateId templateId) {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where("template_id = ?", Long.parseLong(templateId.value()))
                    .orderBy("version_no DESC, id DESC");
            return versionMapper.selectListByQuery(query).stream().map(converter::toDomain).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt template versions", ex);
        }
    }
}
