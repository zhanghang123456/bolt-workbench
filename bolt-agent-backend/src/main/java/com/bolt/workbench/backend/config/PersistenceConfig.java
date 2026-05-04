package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.infrastructure.persistence.config.PersistenceProperties;
import javax.sql.DataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import reactor.core.scheduler.Schedulers;

/**
 * 统一注册持久化阶段的基础属性与启动探活入口，避免连接检查逻辑散落在业务代码中。
 */
@Slf4j
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PersistenceProperties.class)
public class PersistenceConfig {

    /**
     * 应用启动后异步探测数据库和 Redis，既保留可观测性，又不阻塞 WebFlux 主链路。
     */
    @Bean
    public ApplicationListener<ApplicationReadyEvent> infrastructureAvailabilityListener(
            ObjectProvider<DataSource> dataSourceProvider,
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            PersistenceProperties persistenceProperties
    ) {
        return event -> {
            if (!persistenceProperties.getStartupCheck().isEnabled()) {
                log.info("Persistence startup check disabled by configuration.");
                return;
            }
            Schedulers.boundedElastic().schedule(() -> {
                checkDataSource(dataSourceProvider.getIfAvailable(), persistenceProperties);
                checkRedis(redisTemplateProvider.getIfAvailable(), persistenceProperties);
            });
        };
    }

    /**
     * 数据源存在时执行轻量级 `isValid` 校验，失败只记录日志，不改变现有 HTTP 错误结构。
     */
    private void checkDataSource(DataSource dataSource, PersistenceProperties persistenceProperties) {
        if (dataSource == null) {
            log.info("Datasource bean not configured yet, skip startup check.");
            return;
        }
        try (var connection = dataSource.getConnection()) {
            boolean valid = connection.isValid((int) persistenceProperties.getStartupCheck().getDataSourceTimeout().getSeconds());
            if (valid) {
                log.info("Datasource startup check passed.");
                return;
            }
            log.warn("Datasource startup check returned invalid connection.");
        } catch (Exception ex) {
            log.warn("Datasource startup check failed: {}", ex.getMessage());
        }
    }

    /**
     * Redis 存在时执行一次 `PING`，把连通性问题留在日志层，避免影响现有兼容接口。
     */
    private void checkRedis(StringRedisTemplate redisTemplate, PersistenceProperties persistenceProperties) {
        if (redisTemplate == null) {
            log.info("Redis template bean not configured yet, skip startup check.");
            return;
        }
        try {
            String pong = redisTemplate.execute((RedisCallback<String>) connection -> connection.ping());
            if ("PONG".equalsIgnoreCase(pong)) {
                log.info("Redis startup check passed.");
                return;
            }
            log.warn("Redis startup check returned unexpected response: {}", pong);
        } catch (Exception ex) {
            log.warn(
                    "Redis startup check failed within {} ms: {}",
                    persistenceProperties.getStartupCheck().getRedisTimeout().toMillis(),
                    ex.getMessage()
            );
        }
    }
}
