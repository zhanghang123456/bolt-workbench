package com.bolt.workbench.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 启动级烟测：覆盖 Spring Bean 构造器选择和配置装配，避免单元测试通过但应用上下文无法启动。
 */
@SpringBootTest(properties = {
        "spring.flyway.enabled=false",
        "bolt.persistence.startup-check.enabled=false",
        "spring.datasource.hikari.initialization-fail-timeout=0",
        "bolt.model.dynamic-cache.mode=memory"
})
class ApplicationContextSmokeTest {

    @Test
    void contextLoads() {
        // 只要 Spring Boot 上下文能完整启动，构造器注入和基础 Bean 装配即通过。
    }
}
