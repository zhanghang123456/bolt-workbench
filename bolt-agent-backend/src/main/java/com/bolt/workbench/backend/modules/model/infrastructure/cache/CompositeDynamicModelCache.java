package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 组合缓存：优先 Redis，回退内存；写入和驱逐同时作用于两层。
 */
@Slf4j
@RequiredArgsConstructor
public class CompositeDynamicModelCache implements DynamicModelCache {

    private final DynamicModelCache redisCache;
    private final DynamicModelCache memoryCache;

    @Override
    public Optional<List<ModelInfo>> get(DynamicModelCacheKey key) {
        try {
            Optional<List<ModelInfo>> redisHit = redisCache.get(key);
            return redisHit.isPresent() ? redisHit : memoryCache.get(key);
        } catch (Exception exception) {
            log.warn("Redis cache read failed, fallback to memory cache: {}", exception.getMessage());
            return memoryCache.get(key);
        }
    }

    @Override
    public void put(DynamicModelCacheKey key, List<ModelInfo> models, Duration ttl) {
        // 两层都写入，保证 Redis 故障后内存层仍可继续命中。
        memoryCache.put(key, models, ttl);
        try {
            redisCache.put(key, models, ttl);
        } catch (Exception exception) {
            log.warn("Redis cache write failed, kept memory cache only: {}", exception.getMessage());
        }
    }

    @Override
    public void evict(DynamicModelCacheKey key) {
        memoryCache.evict(key);
        try {
            redisCache.evict(key);
        } catch (Exception exception) {
            log.warn("Redis cache eviction failed, evicted memory cache only: {}", exception.getMessage());
        }
    }

    @Override
    public void evictProvider(String providerName) {
        memoryCache.evictProvider(providerName);
        try {
            redisCache.evictProvider(providerName);
        } catch (Exception exception) {
            log.warn("Redis provider cache eviction failed, evicted memory cache only: {}", exception.getMessage());
        }
    }
}

