package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionService;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class CompositeCredentialResolver {

    private static final Logger log = LoggerFactory.getLogger(CompositeCredentialResolver.class);

    private final ProviderCredentialResolutionService providerCredentialResolutionService;

    /**
     * 兼容旧调用入口，但真实解析统一委托给新的 orchestration service，避免业务层再直接拼 resolver。
     */
    public ProviderCredentialContext resolve(
            String providerName,
            RequestContext requestContext,
            Map<String, Object> requestBody,
            ProviderRuntimeConfig runtimeConfig) {
        ProviderCredentialResolutionResult resolved = providerCredentialResolutionService.resolve(
                ProviderCredentialResolutionCommand.builder()
                        .provider(providerName)
                        .requestContext(requestContext)
                        .requestBody(requestBody == null ? Map.of() : requestBody)
                        .runtimeConfig(runtimeConfig)
                        .build());
        ProviderCredentialContext merged = ProviderCredentialContext.builder()
                .providerName(resolved.getProvider())
                .apiKey(resolved.getRuntimeCredential() == null ? null : resolved.getRuntimeCredential().getApiKey())
                .baseUrl(resolved.getBaseUrl())
                .enabled(resolved.getEnabled())
                .rawSettings(resolved.getRawSettings() == null ? new LinkedHashMap<>() : new LinkedHashMap<>(resolved.getRawSettings()))
                .credentialSource(resolved.getCredentialSource())
                .build();

        log.info(
                "Resolved provider credential context provider={} source={} hasApiKey={} hasBaseUrl={}",
                merged.getProviderName(),
                merged.getCredentialSource(),
                merged.hasApiKey(),
                merged.hasBaseUrl());

        return merged;
    }
}
