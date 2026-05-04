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
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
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

    @Bean
    @ConditionalOnBean(StringRedisTemplate.class)
    public RedisDynamicModelCache redisDynamicModelCache(
            StringRedisTemplate redisTemplate,
            CacheKeyPolicy cacheKeyPolicy,
            RedisCacheConfig redisCacheConfig,
            ObjectMapper objectMapper
    ) {
        return new RedisDynamicModelCache(redisTemplate, cacheKeyPolicy, redisCacheConfig, objectMapper);
    }

    @Bean
    public DynamicModelCache dynamicModelCache(
            DynamicModelCacheProperties properties,
            InMemoryDynamicModelCache memoryCache,
            org.springframework.beans.factory.ObjectProvider<RedisDynamicModelCache> redisCacheProvider
    ) {
        RedisDynamicModelCache redisCache = redisCacheProvider.getIfAvailable();
        DynamicModelCacheProperties.Mode mode = properties.getMode();
        if (mode == DynamicModelCacheProperties.Mode.MEMORY) {
            return memoryCache;
        }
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

