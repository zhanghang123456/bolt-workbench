package com.bolt.workbench.backend.config;

import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationMode;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 集中承载 provider capability 的阶段性开关，避免校验模式散落在调用方常量中。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "bolt.provider.capability")
public class ProviderCapabilityConfig {

    /**
     * 默认使用 warn 模式，先保留兼容路径可用性，再逐步收紧到 strict。
     */
    private ModelCapabilityValidationMode validationMode = ModelCapabilityValidationMode.WARN;
}
