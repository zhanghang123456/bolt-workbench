package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptBindingPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptBindingPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptBindingMapper;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * PromptBinding 的 MyBatis-Flex 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisPromptBindingRepository implements PromptBindingRepository {

    private final PromptBindingMapper bindingMapper;
    private final PromptBindingPersistenceConverter converter;
    private final IdGenerator idGenerator;

    @Override
    public PromptBinding save(PromptBinding binding) {
        try {
            if (binding.getId() == null || binding.getId().isBlank()) {
                binding.setId(String.valueOf(idGenerator.nextId()));
            }
            OffsetDateTime now = OffsetDateTime.now();
            if (binding.getCreatedAt() == null) {
                binding.setCreatedAt(now);
            }
            binding.setUpdatedAt(now);
            PromptBindingPo po = converter.toPo(binding);
            if (bindingMapper.selectOneById(po.getId()) == null) {
                bindingMapper.insert(po);
            } else {
                bindingMapper.update(po);
            }
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save prompt binding", ex);
        }
    }

    @Override
    public Optional<PromptBinding> findById(String id) {
        try {
            PromptBindingPo po = bindingMapper.selectOneById(Long.parseLong(id));
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt binding", ex);
        }
    }

    @Override
    public List<PromptBinding> findByTemplateId(PromptTemplateId templateId) {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where("template_id = ?", Long.parseLong(templateId.value()))
                    .orderBy("priority DESC, id ASC");
            return bindingMapper.selectListByQuery(query).stream().map(converter::toDomain).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt bindings", ex);
        }
    }
}
