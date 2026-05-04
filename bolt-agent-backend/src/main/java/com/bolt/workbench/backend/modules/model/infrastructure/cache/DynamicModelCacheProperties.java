package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 动态模型缓存模式配置：支持 memory / redis / composite 三种装配策略。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "bolt.model.dynamic-cache")
public class DynamicModelCacheProperties {

    private Mode mode = Mode.MEMORY;

    public enum Mode {
        MEMORY,
        REDIS,
        COMPOSITE
    }
}

