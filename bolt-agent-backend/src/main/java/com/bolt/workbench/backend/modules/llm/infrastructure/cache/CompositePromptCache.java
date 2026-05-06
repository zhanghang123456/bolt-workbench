package com.bolt.workbench.backend.modules.llm.infrastructure.cache;

import com.bolt.workbench.backend.modules.llm.application.prompt.PromptResolutionResult;
import java.time.Duration;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Redis + 本地双层 Prompt cache，Redis 故障时回退本地缓存。
 */
@Slf4j
@RequiredArgsConstructor
public class CompositePromptCache implements PromptCache {

    private final PromptCache redisCache;
    private final PromptCache localCache;

    @Override
    public Optional<PromptResolutionResult> get(String key) {
        try {
            Optional<PromptResolutionResult> redisHit = redisCache.get(key);
            return redisHit.isPresent() ? redisHit : localCache.get(key);
        } catch (Exception ex) {
            log.warn("Prompt cache read failed, fallback to local: {}", ex.getMessage());
            return localCache.get(key);
        }
    }

    @Override
    public void put(String key, PromptResolutionResult result, Duration ttl) {
        localCache.put(key, result, ttl);
        try {
            redisCache.put(key, result, ttl);
        } catch (Exception ex) {
            log.warn("Prompt cache redis write failed, local cache kept: {}", ex.getMessage());
        }
    }

    @Override
    public void evict(String key) {
        localCache.evict(key);
        redisCache.evict(key);
    }

    @Override
    public void evictTemplate(String templateKey) {
        localCache.evictTemplate(templateKey);
        redisCache.evictTemplate(templateKey);
    }
}
