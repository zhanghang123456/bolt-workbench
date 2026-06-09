package com.bolt.workbench.backend.modules.model.application.credential;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionStep;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ConfigCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderDefaultCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 运行时凭证只允许来自服务端配置与 provider 默认值，彻底切断 request/header/cookie/profile 回流。
 */
@Service
@RequiredArgsConstructor
public class DefaultProviderCredentialResolutionService implements ProviderCredentialResolutionService {

    private final ProviderCredentialResolverProperties providerCredentialResolverProperties;
    private final ConfigCredentialResolver configCredentialResolver;
    private final ProviderDefaultCredentialResolver providerDefaultCredentialResolver;
    private final CredentialRedactor credentialRedactor;

    /**
     * 按 config-only 顺序解析后端配置/default，并把命中过程压成安全 trace。
     */
    @Override
    public ProviderCredentialResolutionResult resolve(ProviderCredentialResolutionCommand command) {
        String provider = normalizeProvider(command == null ? null : command.getProvider());
        ProviderCredentialContext selected = null;
        String baseUrl = null;
        Boolean enabled = null;
        Map<String, Object> rawSettings = new LinkedHashMap<>();
        List<ProviderResolutionStep> steps = new ArrayList<>();

        if (providerCredentialResolverProperties.isConfigEnabled()) {
            Optional<ProviderCredentialContext> configContext = configCredentialResolver.resolve(
                    provider,
                    command == null ? null : command.getRequestContext(),
                    Map.of(),
                    command == null ? null : command.getRuntimeConfig());
            if (configContext.isPresent()) {
                selected = configContext.get();
                baseUrl = selected.getBaseUrl();
                enabled = selected.getEnabled();
                mergeRawSettings(rawSettings, selected);
                steps.add(step(steps.size() + 1, "server-config", selected, true));
            } else {
                steps.add(step(steps.size() + 1, "server-config", null, false));
            }
        }

        if (selected == null && providerCredentialResolverProperties.isDefaultEnabled()) {
            Optional<ProviderCredentialContext> defaultContext = providerDefaultCredentialResolver.resolve(
                    provider,
                    command == null ? null : command.getRequestContext(),
                    Map.of(),
                    command == null ? null : command.getRuntimeConfig());
            if (defaultContext.isPresent()) {
                selected = defaultContext.get();
                baseUrl = selected.getBaseUrl();
                enabled = selected.getEnabled();
                mergeRawSettings(rawSettings, selected);
                steps.add(step(steps.size() + 1, "provider-default", selected, true));
            } else {
                steps.add(step(steps.size() + 1, "provider-default", null, false));
            }
        }

        boolean credentialOptional = command != null
                && command.getRuntimeConfig() != null
                && command.getRuntimeConfig().isCredentialOptional();
        if (!credentialOptional && (selected == null || !hasText(selected.getApiKey()))) {
            throw new BizException(
                    ErrorCodes.CREDENTIAL_NOT_FOUND,
                    "Invalid or missing API key",
                    details("provider", provider, "credentialOptional", false));
        }

        ProviderCredentialRef credentialRef = selected == null ? null : ProviderCredentialRef.builder()
                .referenceId("config:" + provider)
                .credentialSource(selected.getCredentialSource())
                .secretHint(credentialRedactor.toSecretHint(selected.getApiKey()))
                .managed(false)
                .legacy(false)
                .attribute("provider", provider)
                .build();
        ProviderRuntimeCredential runtimeCredential = ProviderRuntimeCredential.builder()
                .provider(provider)
                .source(selected == null ? CredentialSource.UNKNOWN : selected.getCredentialSource())
                .credentialRefId(credentialRef == null ? null : credentialRef.getReferenceId())
                .secretHint(credentialRef == null ? null : credentialRef.getSecretHint())
                .apiKey(selected == null ? null : selected.getApiKey())
                .build();
        ProviderResolutionTrace trace = ProviderResolutionTrace.builder()
                .steps(steps)
                .legacyPriorityMode("config-only")
                .build()
                .withSelection(
                        selected == null ? "credential-missing" : "config-only-resolution",
                        runtimeCredential.getSource(),
                        credentialRef == null ? null : credentialRef.getReferenceId(),
                        credentialRef == null ? null : credentialRef.getSecretHint(),
                        ProviderConfigScope.ENVIRONMENT,
                        false);
        return ProviderCredentialResolutionResult.builder()
                .provider(provider)
                .baseUrl(baseUrl)
                .enabled(enabled)
                .credentialRef(credentialRef)
                .runtimeCredential(runtimeCredential)
                .credentialSource(runtimeCredential.getSource())
                .resolutionTrace(trace)
                .resolved(selected != null || credentialOptional)
                .credentialOptional(credentialOptional)
                .rawSettings(rawSettings)
                .build();
    }

    /**
     * trace 中只保留安全 hint 和来源，不记录明文 secret。
     */
    private ProviderResolutionStep step(
            int order,
            String source,
            ProviderCredentialContext context,
            boolean matched) {
        return ProviderResolutionStep.builder()
                .order(order)
                .scope(ProviderConfigScope.ENVIRONMENT)
                .source(source)
                .reason(matched ? "matched" : "not-matched")
                .matched(matched)
                .selected(matched)
                .legacy(false)
                .credentialSource(context == null ? null : context.getCredentialSource())
                .credentialRefId(matched && context != null ? "config:" + context.getProviderName() : null)
                .secretHint(context == null ? null : credentialRedactor.toSecretHint(context.getApiKey()))
                .build();
    }

    private void mergeRawSettings(Map<String, Object> rawSettings, ProviderCredentialContext selected) {
        if (selected != null && selected.getRawSettings() != null && !selected.getRawSettings().isEmpty()) {
            rawSettings.putAll(selected.getRawSettings());
        }
    }

    private static String normalizeProvider(String provider) {
        String canonical = ProviderNameAliases.canonicalize(provider);
        return canonical == null ? provider : canonical;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
