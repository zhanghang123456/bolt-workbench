package com.bolt.workbench.backend.modules.model.application.credential;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Provider credential resolver 开关配置，按 resolver 类型控制 profile/env/default 与 legacy 兼容来源。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "bolt.provider.credential")
public class ProviderCredentialResolverProperties {

    /**
     * 是否启用 ProviderProfileCredentialResolver 作为稳定 profile 凭据来源。
     */
    private boolean profileEnabled = true;

    /**
     * 是否启用 EnvCredentialResolver 读取自部署环境变量。
     */
    private boolean envEnabled = true;

    /**
     * 是否启用 ProviderDefaultCredentialResolver 支持本地 no-auth provider 默认配置。
     */
    private boolean defaultEnabled = true;

    private Legacy legacy = new Legacy();

    /**
     * legacy 兼容输入开关，仅控制旧前端/自部署透传来源，不引入平台统一 key。
     */
    @Data
    public static class Legacy {

        private boolean requestBodyEnabled = true;
        private boolean headerEnabled = true;
        private boolean cookieEnabled = true;
    }
}
