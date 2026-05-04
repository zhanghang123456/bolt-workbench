package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Redis 模式下的降级包装：Redis 异常时回退内存缓存，满足 C-REDIS-06。
 */
@Slf4j
@RequiredArgsConstructor
public class FailSafeDynamicModelCache implements DynamicModelCache {

    private final DynamicModelCache delegate;
    private final DynamicModelCache fallback;

    @Override
    public Optional<List<ModelInfo>> get(DynamicModelCacheKey key) {
        try {
            return delegate.get(key);
        } catch (Exception exception) {
            log.warn("Primary cache read failed, fallback to memory: {}", exception.getMessage());
            return fallback.get(key);
        }
    }

    @Override
    public void put(DynamicModelCacheKey key, List<ModelInfo> models, Duration ttl) {
        try {
            delegate.put(key, models, ttl);
        } catch (Exception exception) {
            log.warn("Primary cache write failed, fallback to memory: {}", exception.getMessage());
            fallback.put(key, models, ttl);
        }
    }

    @Override
    public void evict(DynamicModelCacheKey key) {
        try {
            delegate.evict(key);
        } catch (Exception exception) {
            log.warn("Primary cache evict failed, fallback to memory: {}", exception.getMessage());
            fallback.evict(key);
        }
    }

    @Override
    public void evictProvider(String providerName) {
        try {
            delegate.evictProvider(providerName);
        } catch (Exception exception) {
            log.warn("Primary cache provider evict failed, fallback to memory: {}", exception.getMessage());
            fallback.evictProvider(providerName);
        }
    }
}

