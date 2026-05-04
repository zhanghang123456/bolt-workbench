package com.bolt.workbench.backend.modules.model.domain;

import java.util.Optional;

/**
 * Provider 配置仓储边界，屏蔽底层存储实现与查询语法。
 */
public interface ProviderConfigRepository {

    Optional<ProviderConfigRecord> findByProvider(String provider);

    ProviderConfigRecord save(ProviderConfigRecord configRecord);
}

