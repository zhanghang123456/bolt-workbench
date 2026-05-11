package com.bolt.workbench.backend.modules.model.domain.provider;

import java.util.List;
import java.util.Optional;

/**
 * 定义 ProviderProfile 的持久化入口，统一屏蔽 PO 与 SQL 细节。
 */
public interface ProviderProfileRepository {

    /**
     * 保存或更新单条 profile，并同步默认 credential 引用。
     */
    ProviderProfile save(ProviderProfile profile);

    /**
     * 按 profileId 查询活动 profile，供后续 resolver 或管理能力复用。
     */
    Optional<ProviderProfile> findActiveByProfileId(ProviderProfileId profileId);

    /**
     * 按 scope + scopeId + provider 查询可参与解析的活动 profile。
     */
    List<ProviderProfile> findActiveByScopeAndProvider(
            ProviderConfigScope scope,
            String scopeTargetId,
            String provider);
}
