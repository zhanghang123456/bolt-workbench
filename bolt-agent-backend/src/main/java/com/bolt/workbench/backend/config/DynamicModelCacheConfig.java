package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.infrastructure.cache.CacheKeyPolicy;
import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.CompositeDynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheProperties;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.FailSafeDynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.InMemoryDynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.RedisDynamicModelCache;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * 动态模型缓存装配入口：按配置切换 memory / redis / composite，且保留 Redis 失败降级能力。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(DynamicModelCacheProperties.class)
public class DynamicModelCacheConfig {

    @Bean
    public InMemoryDynamicModelCache inMemoryDynamicModelCache() {
        return new InMemoryDynamicModelCache();
    }

    /**
     * 最终缓存按配置选择 Redis/Composite；Redis Bean 不可用时保持内存降级。
     */
    @Bean
    public DynamicModelCache dynamicModelCache(
            DynamicModelCacheProperties properties,
            InMemoryDynamicModelCache memoryCache,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            CacheKeyPolicy cacheKeyPolicy,
            RedisCacheConfig redisCacheConfig,
            ObjectMapper objectMapper
    ) {
        DynamicModelCacheProperties.Mode mode = properties.getMode();
        if (mode == DynamicModelCacheProperties.Mode.MEMORY) {
            return memoryCache;
        }
        StringRedisTemplate redisTemplate = redisTemplateProvider.getIfAvailable();
        RedisDynamicModelCache redisCache = redisTemplate == null
                ? null
                : new RedisDynamicModelCache(redisTemplate, cacheKeyPolicy, redisCacheConfig, objectMapper);
        if (redisCache == null) {
            log.warn("Dynamic model cache mode={} but Redis cache bean unavailable, fallback to memory mode.", mode);
            return memoryCache;
        }
        if (mode == DynamicModelCacheProperties.Mode.REDIS) {
            return new FailSafeDynamicModelCache(redisCache, memoryCache);
        }
        return new CompositeDynamicModelCache(redisCache, memoryCache);
    }
}
