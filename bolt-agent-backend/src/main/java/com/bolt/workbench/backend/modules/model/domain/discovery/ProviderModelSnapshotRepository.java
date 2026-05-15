package com.bolt.workbench.backend.modules.model.domain.discovery;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import java.util.List;
import java.util.Optional;

/**
 * 动态模型发现 PG snapshot 仓储入口，隔离应用层与 MyBatis 细节。
 */
public interface ProviderModelSnapshotRepository {

    /**
     * 保存成功 snapshot；临时 credential 来源由实现层默认跳过长期持久化。
     */
    void saveSuccess(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, List<ModelInfo> models);

    /**
     * 保存失败 metadata，但不得覆盖最后一次成功模型列表。
     */
    void saveFailure(DynamicModelCacheKey cacheKey, CredentialSource credentialSource, String failureCode, String failureMessage);

    /**
     * 按 cache key 读取 last successful snapshot，作为 Redis miss 或 Provider 失败后的兜底。
     */
    Optional<ProviderModelSnapshot> findLastSuccessful(DynamicModelCacheKey cacheKey);
}
