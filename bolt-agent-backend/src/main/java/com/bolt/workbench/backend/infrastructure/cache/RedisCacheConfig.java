package com.bolt.workbench.backend.infrastructure.cache;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 统一维护 Redis key 前缀与基础 TTL，为后续动态模型缓存和运行态能力提供同一配置源。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "bolt.cache.redis")
public class RedisCacheConfig {

    private String keyPrefix = "bolt";
    private Duration dynamicModelTtl = Duration.ofMinutes(10);
    private Duration runLockTtl = Duration.ofMinutes(15);
    private Duration cancellationTtl = Duration.ofMinutes(30);
}
