package com.bolt.workbench.backend.modules.model.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityOverrideRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityRepository;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter.ModelCapabilityPersistenceConverter;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentModelCapabilityOverridePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentModelCatalogPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentModelCapabilityOverrideMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentModelCatalogMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentModelCapabilityOverrideTableDef;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentModelCatalogTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * 模型能力仓储实现，统一封装 catalog 与 override 的 MyBatis-Flex 读写细节。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisModelCapabilityRepository implements ModelCapabilityRepository {

    private final AgentModelCatalogMapper modelCatalogMapper;
    private final AgentModelCapabilityOverrideMapper overrideMapper;
    private final ModelCapabilityPersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public ModelCapabilityCatalogRecord saveCatalog(ModelCapabilityCatalogRecord record) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            AgentModelCatalogPo existing = modelCatalogMapper.selectOneByQuery(activeCatalogQuery(record.provider(), record.model()));
            if (existing == null) {
                AgentModelCatalogPo po = converter.toCatalogPo(record.toBuilder()
                        .id(record.getId() == null ? idGenerator.nextId() : record.getId())
                        .createdAt(record.getCreatedAt() == null ? now : record.getCreatedAt())
                        .updatedAt(now)
                        .deletedAt(null)
                        .build());
                modelCatalogMapper.insert(po);
                return converter.toCatalogRecord(po);
            }

            AgentModelCatalogPo po = converter.toCatalogPo(record.toBuilder()
                    .id(existing.getId())
                    .createdAt(existing.getCreatedAt())
                    .updatedAt(now)
                    .deletedAt(existing.getDeletedAt())
                    .build());
            modelCatalogMapper.update(po);
            return converter.toCatalogRecord(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save model capability catalog", ex);
        }
    }

    @Override
    public Optional<ModelCapabilityCatalogRecord> findActiveCatalog(String provider, String model) {
        try {
            return Optional.ofNullable(modelCatalogMapper.selectOneByQuery(activeCatalogQuery(provider, model)))
                    .map(converter::toCatalogRecord);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load model capability catalog", ex);
        }
    }

    @Override
    public List<ModelCapabilityCatalogRecord> findActiveCatalogsByProvider(String provider) {
        try {
            return modelCatalogMapper.selectListByQuery(activeCatalogListQuery(provider)).stream()
                    .map(converter::toCatalogRecord)
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load model capability catalogs by provider", ex);
        }
    }

    @Override
    public List<ModelCapabilityCatalogRecord> findAllActiveCatalogs() {
        try {
            return modelCatalogMapper.selectListByQuery(activeCatalogListQuery(null)).stream()
                    .map(converter::toCatalogRecord)
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load model capability catalogs", ex);
        }
    }

    @Override
    public void softDeleteCatalog(Long catalogId, OffsetDateTime deletedAt) {
        mutateCatalog(catalogId, po -> {
            po.setDeletedAt(deletedAt);
            po.setUpdatedAt(deletedAt);
        }, "Failed to soft delete model capability catalog");
    }

    @Override
    public ModelCapabilityOverrideRecord saveOverride(ModelCapabilityOverrideRecord record) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            AgentModelCapabilityOverridePo existing =
                    overrideMapper.selectOneByQuery(activeOverrideQuery(record.provider(), record.model()));
            if (existing == null) {
                AgentModelCapabilityOverridePo po = converter.toOverridePo(record.toBuilder()
                        .id(record.getId() == null ? idGenerator.nextId() : record.getId())
                        .createdAt(record.getCreatedAt() == null ? now : record.getCreatedAt())
                        .updatedAt(now)
                        .deletedAt(null)
                        .build());
                overrideMapper.insert(po);
                return converter.toOverrideRecord(po);
            }

            AgentModelCapabilityOverridePo po = converter.toOverridePo(record.toBuilder()
                    .id(existing.getId())
                    .createdAt(existing.getCreatedAt())
                    .updatedAt(now)
                    .deletedAt(existing.getDeletedAt())
                    .build());
            overrideMapper.update(po);
            return converter.toOverrideRecord(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save model capability override", ex);
        }
    }

    @Override
    public Optional<ModelCapabilityOverrideRecord> findActiveOverride(String provider, String model) {
        try {
            return Optional.ofNullable(overrideMapper.selectOneByQuery(activeOverrideQuery(provider, model)))
                    .map(converter::toOverrideRecord);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load model capability override", ex);
        }
    }

    @Override
    public List<ModelCapabilityOverrideRecord> findActiveOverridesByProvider(String provider) {
        try {
            return overrideMapper.selectListByQuery(activeOverrideListQuery(provider)).stream()
                    .map(converter::toOverrideRecord)
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load model capability overrides by provider", ex);
        }
    }

    @Override
    public List<ModelCapabilityOverrideRecord> findAllActiveOverrides() {
        try {
            return overrideMapper.selectListByQuery(activeOverrideListQuery(null)).stream()
                    .map(converter::toOverrideRecord)
                    .toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load model capability overrides", ex);
        }
    }

    @Override
    public void softDeleteOverride(Long overrideId, OffsetDateTime deletedAt) {
        mutateOverride(overrideId, po -> {
            po.setDeletedAt(deletedAt);
            po.setUpdatedAt(deletedAt);
        }, "Failed to soft delete model capability override");
    }

    /**
     * 构建单条活动 catalog 查询，确保软删除记录不会泄漏给上层。
     */
    private QueryWrapper activeCatalogQuery(String provider, String model) {
        return QueryWrapper.create()
                .from(AgentModelCatalogTableDef.TABLE)
                .where(AgentModelCatalogTableDef.PROVIDER + " = ?", provider)
                .and(AgentModelCatalogTableDef.MODEL + " = ?", model)
                .and(AgentModelCatalogTableDef.DELETED_AT + " IS NULL");
    }

    /**
     * 构建 catalog 列表查询，支持按 provider 收窄或全量扫描。
     */
    private QueryWrapper activeCatalogListQuery(String provider) {
        QueryWrapper query = QueryWrapper.create()
                .from(AgentModelCatalogTableDef.TABLE)
                .where(AgentModelCatalogTableDef.DELETED_AT + " IS NULL");
        if (provider != null && !provider.isBlank()) {
            query.and(AgentModelCatalogTableDef.PROVIDER + " = ?", provider);
        }
        return query.orderBy(AgentModelCatalogTableDef.PROVIDER + " ASC, " + AgentModelCatalogTableDef.MODEL + " ASC");
    }

    /**
     * 构建单条活动 override 查询，保持 disabled 与 deleted 的语义分离。
     */
    private QueryWrapper activeOverrideQuery(String provider, String model) {
        return QueryWrapper.create()
                .from(AgentModelCapabilityOverrideTableDef.TABLE)
                .where(AgentModelCapabilityOverrideTableDef.PROVIDER + " = ?", provider)
                .and(AgentModelCapabilityOverrideTableDef.MODEL + " = ?", model)
                .and(AgentModelCapabilityOverrideTableDef.DELETED_AT + " IS NULL");
    }

    /**
     * 构建 override 列表查询，供后续 resolver 预热或批量装配使用。
     */
    private QueryWrapper activeOverrideListQuery(String provider) {
        QueryWrapper query = QueryWrapper.create()
                .from(AgentModelCapabilityOverrideTableDef.TABLE)
                .where(AgentModelCapabilityOverrideTableDef.DELETED_AT + " IS NULL");
        if (provider != null && !provider.isBlank()) {
            query.and(AgentModelCapabilityOverrideTableDef.PROVIDER + " = ?", provider);
        }
        return query.orderBy(
                AgentModelCapabilityOverrideTableDef.PROVIDER + " ASC, " + AgentModelCapabilityOverrideTableDef.MODEL + " ASC");
    }

    /**
     * 统一执行 catalog 软删除更新，避免每个调用点重复处理空记录分支。
     */
    private void mutateCatalog(Long catalogId, CatalogMutation mutation, String failureMessage) {
        try {
            AgentModelCatalogPo po = modelCatalogMapper.selectOneById(catalogId);
            if (po == null) {
                throw new PersistenceInfrastructureException("Model capability catalog not found: " + catalogId, null);
            }
            mutation.apply(po);
            modelCatalogMapper.update(po);
        } catch (PersistenceInfrastructureException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException(failureMessage, ex);
        }
    }

    /**
     * 统一执行 override 软删除更新，保证异常包装行为与 catalog 一致。
     */
    private void mutateOverride(Long overrideId, OverrideMutation mutation, String failureMessage) {
        try {
            AgentModelCapabilityOverridePo po = overrideMapper.selectOneById(overrideId);
            if (po == null) {
                throw new PersistenceInfrastructureException("Model capability override not found: " + overrideId, null);
            }
            mutation.apply(po);
            overrideMapper.update(po);
        } catch (PersistenceInfrastructureException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException(failureMessage, ex);
        }
    }

    @FunctionalInterface
    private interface CatalogMutation {
        /**
         * 对 catalog PO 应用单次变更，复用统一更新模板。
         */
        void apply(AgentModelCatalogPo po);
    }

    @FunctionalInterface
    private interface OverrideMutation {
        /**
         * 对 override PO 应用单次变更，复用统一更新模板。
         */
        void apply(AgentModelCapabilityOverridePo po);
    }
}
