package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptTemplatePersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplatePo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptTemplateVersionPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateMapper;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptTemplateVersionMapper;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * 新版本化 PromptTemplate 仓储实现，内部封装 MyBatis-Flex Mapper。
 */
@Repository("versionedPromptTemplateRepository")
@RequiredArgsConstructor
public class MyBatisPromptTemplateRepository implements PromptTemplateRepository {

    private final PromptTemplateMapper templateMapper;
    private final PromptTemplateVersionMapper versionMapper;
    private final PromptTemplatePersistenceConverter converter;
    private final IdGenerator idGenerator;

    public boolean existsByTemplateKey(PromptTemplateId id) {
        try {
            return templateMapper.selectOneByMap(Map.of("template_key", id.value())) != null;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to check prompt template existence", ex);
        }
    }

    public Optional<Long> findDatabaseIdByTemplateKey(PromptTemplateId id) {
        try {
            PromptTemplatePo templatePo = templateMapper.selectOneByMap(Map.of("template_key", id.value()));
            return Optional.ofNullable(templatePo).map(PromptTemplatePo::getId);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt template identity", ex);
        }
    }

    @Override
    public Optional<PromptTemplateId> findStorageIdByTemplateKey(PromptTemplateId id) {
        return findDatabaseIdByTemplateKey(id).map(databaseId -> PromptTemplateId.of(String.valueOf(databaseId)));
    }

    @Override
    public Optional<PromptTemplateId> findTemplateKeyByStorageId(PromptTemplateId storageId) {
        try {
            PromptTemplatePo templatePo = templateMapper.selectOneById(Long.parseLong(storageId.value()));
            return Optional.ofNullable(templatePo).map(PromptTemplatePo::getTemplateKey).map(PromptTemplateId::of);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt template key", ex);
        }
    }

    @Override
    public List<PromptTemplate> findAll() {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where("status = ?", "ACTIVE")
                    .orderBy("template_key ASC");
            return templateMapper.selectListByQuery(query).stream()
                    .map(templatePo -> converter.toDomain(templatePo, null))
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to list prompt templates", ex);
        }
    }

    @Override
    public PromptTemplate save(PromptTemplate template) {
        try {
            PromptTemplatePo existing = templateMapper.selectOneByMap(Map.of("template_key", template.getId().value()));
            Long id = existing == null ? idGenerator.nextId() : existing.getId();
            OffsetDateTime now = OffsetDateTime.now();
            PromptTemplatePo po = converter.toPo(template, id);
            po.setName(existing == null || existing.getName() == null ? template.getId().value() : existing.getName());
            po.setCreatedAt(existing == null || existing.getCreatedAt() == null ? now : existing.getCreatedAt());
            po.setUpdatedAt(now);
            if (existing == null) {
                templateMapper.insert(po);
            } else {
                templateMapper.update(po);
            }
            return template;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save prompt template", ex);
        }
    }

    @Override
    public Optional<PromptTemplate> findById(PromptTemplateId id) {
        try {
            PromptTemplatePo templatePo = templateMapper.selectOneByMap(Map.of("template_key", id.value(), "status", "ACTIVE"));
            if (templatePo == null) {
                return Optional.empty();
            }
            QueryWrapper query = QueryWrapper.create()
                    .where("template_id = ?", templatePo.getId())
                    .and("status = ?", "PUBLISHED")
                    .orderBy("version_no DESC, id DESC")
                    .limit(1);
            PromptTemplateVersionPo versionPo = versionMapper.selectOneByQuery(query);
            return Optional.of(converter.toDomain(templatePo, versionPo));
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt template", ex);
        }
    }
}
