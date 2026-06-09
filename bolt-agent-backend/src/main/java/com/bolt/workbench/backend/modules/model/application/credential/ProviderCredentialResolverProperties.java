package com.bolt.workbench.backend.modules.model.application.credential;

import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * 后端 provider 凭证统一绑定到 application*.yml，运行时只从这里和 provider 默认值取配置。
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "bolt.provider.credential")
public class ProviderCredentialResolverProperties {

    /**
     * 是否启用后端 YAML 绑定的 provider 配置。
     */
    private boolean configEnabled = true;

    /**
     * 是否启用 ProviderDefaultCredentialResolver 支持本地 no-auth provider 默认配置。
     */
    private boolean defaultEnabled = true;

    /**
     * 以 provider 名为 key 维护后端静态配置，值允许继续使用环境变量占位。
     */
    private Map<String, ProviderCredentialConfig> providers = new LinkedHashMap<>();

    /**
     * 按 provider 规范名查找配置，兼容别名与大小写差异。
     */
    public ProviderCredentialConfig resolveProvider(String providerName) {
        String canonicalProvider = ProviderNameAliases.canonicalize(providerName);
        if (canonicalProvider == null || providers == null || providers.isEmpty()) {
            return null;
        }
        ProviderCredentialConfig exact = providers.get(canonicalProvider);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, ProviderCredentialConfig> entry : providers.entrySet()) {
            if (sameProvider(entry.getKey(), canonicalProvider)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * provider 扩展配置只保留运行时真正消费的字段，避免把敏感信息混入 raw settings。
     */
    @Data
    public static class ProviderCredentialConfig {

        private Boolean enabled;
        private String apiKey;
        private String baseUrl;
        private String openAiLikeApiModels;

        /**
         * 仅把非敏感扩展项压成 raw settings，供 OpenAI-like 目录回退等场景复用。
         */
        public Map<String, Object> toRawSettings() {
            Map<String, Object> rawSettings = new LinkedHashMap<>();
            if (hasText(openAiLikeApiModels)) {
                rawSettings.put("openAiLikeApiModels", openAiLikeApiModels);
            }
            return rawSettings;
        }

        /**
         * 判断当前节点是否真的声明了可用配置，避免空 YAML 节点误判为命中。
         */
        public boolean hasConfiguredValue() {
            return enabled != null || hasText(apiKey) || hasText(baseUrl) || hasText(openAiLikeApiModels);
        }

        private boolean hasText(String value) {
            return value != null && !value.isBlank();
        }
    }

    /**
     * 用统一别名解析比较 provider 名，避免 YAML key 写法和运行时名称不一致。
     */
    private boolean sameProvider(String configuredName, String expectedName) {
        String canonicalConfigured = ProviderNameAliases.canonicalize(configuredName);
        return canonicalConfigured != null && canonicalConfigured.equals(expectedName);
    }
}
