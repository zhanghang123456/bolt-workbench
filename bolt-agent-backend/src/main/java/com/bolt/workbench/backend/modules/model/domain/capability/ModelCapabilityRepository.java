package com.bolt.workbench.backend.modules.model.domain.capability;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 定义模型能力 catalog 与 override 的统一持久化入口。
 */
public interface ModelCapabilityRepository {

    /**
     * 保存或更新活动 catalog 记录，供后续 resolver 读取静态能力底座。
     */
    ModelCapabilityCatalogRecord saveCatalog(ModelCapabilityCatalogRecord record);

    /**
     * 按 provider + model 查询未软删除的 catalog 记录。
     */
    Optional<ModelCapabilityCatalogRecord> findActiveCatalog(String provider, String model);

    /**
     * 按 provider 列出未软删除的 catalog 记录，供模型目录批量装配复用。
     */
    List<ModelCapabilityCatalogRecord> findActiveCatalogsByProvider(String provider);

    /**
     * 列出全部未软删除的 catalog 记录，便于 resolver 或后台任务全量扫描。
     */
    List<ModelCapabilityCatalogRecord> findAllActiveCatalogs();

    /**
     * 对 catalog 记录执行软删除，避免直接物理删除影响审计与排障。
     */
    void softDeleteCatalog(Long catalogId, OffsetDateTime deletedAt);

    /**
     * 保存或更新活动 override 记录，供后续合并链路覆盖默认能力。
     */
    ModelCapabilityOverrideRecord saveOverride(ModelCapabilityOverrideRecord record);

    /**
     * 按 provider + model 查询未软删除的 override 记录。
     */
    Optional<ModelCapabilityOverrideRecord> findActiveOverride(String provider, String model);

    /**
     * 按 provider 列出未软删除的 override 记录，便于批量构建覆盖索引。
     */
    List<ModelCapabilityOverrideRecord> findActiveOverridesByProvider(String provider);

    /**
     * 列出全部未软删除的 override 记录，供统一解析器预热或后台任务使用。
     */
    List<ModelCapabilityOverrideRecord> findAllActiveOverrides();

    /**
     * 对 override 记录执行软删除，确保禁用状态与删除语义可区分。
     */
    void softDeleteOverride(Long overrideId, OffsetDateTime deletedAt);
}
