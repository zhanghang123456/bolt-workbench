package com.bolt.workbench.backend.infrastructure.persistence.config;

import java.time.Duration;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 维护持久化基础设施的非业务属性，保证连接探测与后续扩展都从统一前缀读取。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "bolt.persistence")
public class PersistenceProperties {

    private StartupCheck startupCheck = new StartupCheck();

    /**
     * 启动探测只承担可观测性职责，不用于强制阻断应用启动。
     */
    @Getter
    @Setter
    public static class StartupCheck {

        private boolean enabled = true;
        private Duration dataSourceTimeout = Duration.ofSeconds(1);
        private Duration redisTimeout = Duration.ofSeconds(1);
    }
}
