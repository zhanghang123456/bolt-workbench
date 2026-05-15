package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.infrastructure.cache.CacheKeyPolicy;
import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis 动态模型缓存实现：仅保存模型列表 JSON，不写入任何凭证明文。
 */
@Slf4j
@RequiredArgsConstructor
public class RedisDynamicModelCache implements DynamicModelCache {

    private static final TypeReference<List<ModelInfo>> MODEL_LIST_TYPE = new TypeReference<>() {
    };

    private final StringRedisTemplate redisTemplate;
    private final CacheKeyPolicy cacheKeyPolicy;
    private final RedisCacheConfig redisCacheConfig;
    private final ObjectMapper objectMapper;

    @Override
    public Optional<List<ModelInfo>> get(DynamicModelCacheKey key) {
        String redisKey = toRedisKey(key);
        try {
            String payload = redisTemplate.opsForValue().get(redisKey);
            if (payload == null || payload.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(List.copyOf(objectMapper.readValue(payload, MODEL_LIST_TYPE)));
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to read dynamic model cache from Redis", exception);
        }
    }

    @Override
    public void put(DynamicModelCacheKey key, List<ModelInfo> models, Duration ttl) {
        String redisKey = toRedisKey(key);
        try {
            String payload = objectMapper.writeValueAsString(models);
            redisTemplate.opsForValue().set(redisKey, payload, ttl == null ? redisCacheConfig.getDynamicModelTtl() : ttl);
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to write dynamic model cache to Redis", exception);
        }
    }

    @Override
    public void evict(DynamicModelCacheKey key) {
        try {
            redisTemplate.delete(toRedisKey(key));
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to evict dynamic model cache from Redis", exception);
        }
    }

    @Override
    public void evictProvider(String providerName) {
        // Redis 按 provider+hash 精确键写入，批量按 provider 扫描会引入 O(N) key 扫描开销，此处只记录并交由 TTL 自然过期。
        log.debug("Skip provider-wide Redis eviction for provider={} and rely on TTL expiration.", providerName);
    }

    private String toRedisKey(DynamicModelCacheKey key) {
        return cacheKeyPolicy.dynamicModelListKey(
                key.getProviderName(),
                key.getCredentialHash(),
                key.getBaseUrlHash(),
                key.getProfileScopeHash());
    }
}
