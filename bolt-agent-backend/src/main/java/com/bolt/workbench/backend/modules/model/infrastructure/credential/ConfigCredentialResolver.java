package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolverProperties;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolverProperties.ProviderCredentialConfig;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 统一从后端 application*.yml 绑定的 provider 配置读取凭证，支持环境变量占位但不再直读前端 env。
 */
@Component
@RequiredArgsConstructor
public class ConfigCredentialResolver implements CredentialResolver {

    private final ProviderCredentialResolverProperties providerCredentialResolverProperties;

    /**
     * 只消费后端 YAML 已绑定的 provider 配置，并把非敏感扩展项透传给后续 runtime/profile 使用。
     */
    @Override
    public Optional<ProviderCredentialContext> resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        String resolvedProvider = ProviderNameAliases.canonicalize(providerName);
        if (resolvedProvider == null) {
            return Optional.empty();
        }

        ProviderCredentialConfig configured = providerCredentialResolverProperties.resolveProvider(resolvedProvider);
        if (configured == null || !configured.hasConfiguredValue()) {
            return Optional.empty();
        }

        String apiKey = blankToNull(configured.getApiKey());
        String baseUrl = normalize(configured.getBaseUrl());
        if (apiKey == null && baseUrl == null && configured.toRawSettings().isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(ProviderCredentialContext.builder()
                .providerName(resolvedProvider)
                .apiKey(apiKey)
                .baseUrl(baseUrl)
                .enabled(configured.getEnabled())
                .rawSettings(configured.toRawSettings())
                .credentialSource(CredentialSource.SERVER_CONFIG)
                .build());
    }

    /**
     * 统一把空白值视为未配置，避免把空字符串带进 runtime endpoint/credential。
     */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * baseUrl 写入 runtime 前统一去掉尾部斜杠，避免下游重复拼接时出现双斜杠。
     */
    private String normalize(String value) {
        String normalized = blankToNull(value);
        if (normalized != null && normalized.endsWith("/")) {
            return normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
