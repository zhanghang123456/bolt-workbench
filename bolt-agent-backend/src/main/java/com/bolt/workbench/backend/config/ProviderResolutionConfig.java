package com.bolt.workbench.backend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 集中承载 Provider credential 解析阶段开关，避免优先级与 legacy 兼容判断散落在业务代码中。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "bolt.provider.resolution")
public class ProviderResolutionConfig {

    /**
     * 默认先尝试 profile，再回退 legacy 兼容路径，符合阶段二推荐顺序。
     */
    private LegacyPriority legacyPriority = LegacyPriority.AFTER_PROFILE;

    /**
     * 控制是否允许读取旧请求体中的明文 credential。
     */
    private boolean allowRequestBodyCredential = true;

    /**
     * 控制是否允许读取旧 Cookie 中的 credential 与 provider setting。
     */
    private boolean allowCookieCredential = true;

    /**
     * 控制是否允许读取透传 Header 中的 credential。
     */
    private boolean allowHeaderCredential = true;

    public enum LegacyPriority {
        BEFORE_PROFILE,
        AFTER_PROFILE,
        DISABLED
    }
}
