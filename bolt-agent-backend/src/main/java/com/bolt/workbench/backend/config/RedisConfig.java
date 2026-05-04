package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.infrastructure.cache.RedisCacheConfig;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 集中注册 Redis 缓存命名与 TTL 属性，避免后续缓存组件各自重复声明配置前缀。
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(RedisCacheConfig.class)
public class RedisConfig {
}
