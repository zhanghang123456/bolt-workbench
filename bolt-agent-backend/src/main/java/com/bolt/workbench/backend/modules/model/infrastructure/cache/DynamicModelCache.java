package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

public interface DynamicModelCache {

    Optional<List<ModelInfo>> get(DynamicModelCacheKey key);

    void put(DynamicModelCacheKey key, List<ModelInfo> models, Duration ttl);

    void evict(DynamicModelCacheKey key);

    void evictProvider(String providerName);
}
