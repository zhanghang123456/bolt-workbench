package com.bolt.workbench.backend.modules.model.application.credential;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.config.ProviderResolutionConfig;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionStep;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CookieCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.EnvCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.HeaderCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderDefaultCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderProfileCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderProfileResolution;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.RequestBodyCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 统一编排 profile 与 legacy credential 解析顺序，并确保明文 secret 只停留在运行时对象中。
 */
@Service
@RequiredArgsConstructor
public class DefaultProviderCredentialResolutionService implements ProviderCredentialResolutionService {

    private final ProviderResolutionConfig providerResolutionConfig;
    private final ProviderProfileCredentialResolver providerProfileCredentialResolver;
    private final RequestBodyCredentialResolver requestBodyCredentialResolver;
    private final HeaderCredentialResolver headerCredentialResolver;
    private final CookieCredentialResolver cookieCredentialResolver;
    private final EnvCredentialResolver envCredentialResolver;
    private final ProviderDefaultCredentialResolver providerDefaultCredentialResolver;
    private final CredentialRedactor credentialRedactor;

    /**
     * 统一产出 credential ref、runtime credential 与安全 trace；必需 credential 缺失时直接抛统一错误。
     */
    @Override
    public ProviderCredentialResolutionResult resolve(ProviderCredentialResolutionCommand command) {
        ResolutionAccumulator accumulator = ResolutionAccumulator.initialize(command, providerResolutionConfig.getLegacyPriority());
        Optional<ProviderProfileResolution> profileResolution = providerProfileCredentialResolver.resolve(
                command.getProfileCandidates(),
                command.getProviderConfigRef());
        if (providerResolutionConfig.getLegacyPriority() == ProviderResolutionConfig.LegacyPriority.BEFORE_PROFILE) {
            applyLegacyResolvers(command, accumulator);
            applyProfileResolution(profileResolution, accumulator);
        } else {
            applyProfileResolution(profileResolution, accumulator);
            if (providerResolutionConfig.getLegacyPriority() == ProviderResolutionConfig.LegacyPriority.AFTER_PROFILE) {
                applyLegacyResolvers(command, accumulator);
            }
        }
        return finalizeResult(command, accumulator);
    }

    /**
     * 按配置开关执行 legacy resolver 链，保留旧顺序但不让明文泄露到 trace。
     */
    private void applyLegacyResolvers(ProviderCredentialResolutionCommand command, ResolutionAccumulator accumulator) {
        if (providerResolutionConfig.isAllowRequestBodyCredential()) {
            applyLegacyResolver(command, accumulator, requestBodyCredentialResolver, "request-body");
        }
        if (providerResolutionConfig.isAllowHeaderCredential()) {
            applyLegacyResolver(command, accumulator, headerCredentialResolver, "request-header");
        }
        if (providerResolutionConfig.isAllowCookieCredential()) {
            applyLegacyResolver(command, accumulator, cookieCredentialResolver, "legacy-cookie");
        }
        applyLegacyResolver(command, accumulator, envCredentialResolver, "server-env");
        applyLegacyResolver(command, accumulator, providerDefaultCredentialResolver, "provider-default");
    }

    /**
     * 单个 legacy resolver 命中后只合并安全字段，secret 仅保留在运行时 accumulator 中。
     */
    private void applyLegacyResolver(
            ProviderCredentialResolutionCommand command,
            ResolutionAccumulator accumulator,
            CredentialResolver resolver,
            String source) {
        Optional<ProviderCredentialContext> optional = resolver.resolve(
                accumulator.provider,
                command.getRequestContext(),
                command.getRequestBody(),
                command.getRuntimeConfig());
        if (optional.isEmpty()) {
            accumulator.appendStep(source, null, false, false, true, "not-matched", null, null, null);
            return;
        }
        ProviderCredentialContext candidate = optional.get();
        ProviderCredentialRef syntheticRef = buildLegacyRef(accumulator.provider, candidate);
        if (accumulator.credentialRef == null && syntheticRef != null) {
            accumulator.credentialRef = syntheticRef;
        }
        if (accumulator.baseUrl == null && hasText(candidate.getBaseUrl())) {
            accumulator.baseUrl = candidate.getBaseUrl();
        }
        if (accumulator.enabled == null && candidate.getEnabled() != null) {
            accumulator.enabled = candidate.getEnabled();
        }
        if (accumulator.rawSettings.isEmpty() && candidate.getRawSettings() != null && !candidate.getRawSettings().isEmpty()) {
            accumulator.rawSettings.putAll(candidate.getRawSettings());
        }
        if (hasText(candidate.getApiKey()) && !accumulator.hasUsableRuntimeCredential()) {
            accumulator.runtimeApiKey = candidate.getApiKey();
            accumulator.runtimeSource = candidate.getCredentialSource();
            accumulator.runtimeSecretHint = credentialRedactor.toSecretHint(candidate.getApiKey());
            accumulator.legacyUsed = true;
        }
        boolean selected = syntheticRef != null && syntheticRef.equals(accumulator.credentialRef);
        accumulator.appendStep(
                source,
                null,
                true,
                selected,
                true,
                "matched",
                candidate.getCredentialSource(),
                syntheticRef == null ? null : syntheticRef.getReferenceId(),
                syntheticRef == null ? null : syntheticRef.getSecretHint());
    }

    /**
     * profile 只写入安全引用与 endpoint 事实；在 before-profile 模式下不会覆盖已命中的 legacy 引用。
     */
    private void applyProfileResolution(
            Optional<ProviderProfileResolution> profileResolution,
            ResolutionAccumulator accumulator) {
        if (profileResolution.isEmpty()) {
            accumulator.appendStep("provider-profile", null, false, false, false, "not-matched", null, null, null);
            return;
        }
        ProviderProfileResolution resolved = profileResolution.get();
        ProviderProfile profile = resolved.getProfile();
        if (accumulator.baseUrl == null && hasText(resolved.getBaseUrl())) {
            accumulator.baseUrl = resolved.getBaseUrl();
        }
        if (accumulator.enabled == null && resolved.getEnabled() != null) {
            accumulator.enabled = resolved.getEnabled();
        }
        if (accumulator.rawSettings.isEmpty() && resolved.getRawSettings() != null && !resolved.getRawSettings().isEmpty()) {
            accumulator.rawSettings.putAll(resolved.getRawSettings());
        }
        boolean selected = false;
        if (accumulator.credentialRef == null && resolved.getCredentialRef() != null) {
            accumulator.credentialRef = resolved.getCredentialRef();
            selected = true;
        }
        if (accumulator.profileId == null && profile != null) {
            accumulator.profileId = profile.getProfileId();
            accumulator.resolvedScope = profile.getScope();
        }
        accumulator.appendStep(
                "provider-profile",
                profile == null ? null : profile.getScope(),
                true,
                selected,
                false,
                resolved.getReason(),
                resolved.getCredentialRef() == null ? null : resolved.getCredentialRef().getCredentialSource(),
                resolved.getCredentialRef() == null ? null : resolved.getCredentialRef().getReferenceId(),
                resolved.getCredentialRef() == null ? null : resolved.getCredentialRef().getSecretHint());
    }

    /**
     * 收尾阶段统一构建 runtime credential 与 trace，并在必要时抛出不含明文的缺失错误。
     */
    private ProviderCredentialResolutionResult finalizeResult(
            ProviderCredentialResolutionCommand command,
            ResolutionAccumulator accumulator) {
        boolean credentialOptional = command.getRuntimeConfig() != null && command.getRuntimeConfig().isCredentialOptional();
        if (!credentialOptional && !accumulator.hasUsableRuntimeCredential()) {
            throw new BizException(
                    ErrorCodes.CREDENTIAL_NOT_FOUND,
                    "Invalid or missing API key",
                    details(
                            "provider", accumulator.provider,
                            "legacyPriority", providerResolutionConfig.getLegacyPriority().name(),
                            "credentialOptional", false));
        }
        ProviderRuntimeCredential runtimeCredential = ProviderRuntimeCredential.builder()
                .provider(accumulator.provider)
                .source(accumulator.resolveCredentialSource())
                .credentialRefId(accumulator.credentialRef == null ? null : accumulator.credentialRef.getReferenceId())
                .secretHint(accumulator.resolveSecretHint())
                .apiKey(accumulator.runtimeApiKey)
                .build();
        ProviderResolutionTrace trace = ProviderResolutionTrace.builder()
                .steps(List.copyOf(accumulator.steps))
                .legacyPriorityMode(providerResolutionConfig.getLegacyPriority().name().toLowerCase())
                .build()
                .withSelection(
                        accumulator.profileId == null ? "credential-only-resolution" : "profile-and-credential-resolution",
                        accumulator.resolveCredentialSource(),
                        accumulator.credentialRef == null ? null : accumulator.credentialRef.getReferenceId(),
                        accumulator.resolveSecretHint(),
                        accumulator.resolvedScope,
                        accumulator.legacyUsed);
        return ProviderCredentialResolutionResult.builder()
                .provider(accumulator.provider)
                .profileId(accumulator.profileId)
                .baseUrl(accumulator.baseUrl)
                .enabled(accumulator.enabled)
                .credentialRef(accumulator.credentialRef)
                .runtimeCredential(runtimeCredential)
                .credentialSource(accumulator.resolveCredentialSource())
                .resolutionTrace(trace)
                .credentialOptional(credentialOptional)
                .rawSettings(accumulator.rawSettings)
                .build();
    }

    /**
     * 为 legacy 命中的 secret 生成安全引用，供 trace 和后续运行时对象统一引用。
     */
    private ProviderCredentialRef buildLegacyRef(String provider, ProviderCredentialContext candidate) {
        if (candidate == null || candidate.getCredentialSource() == null) {
            return null;
        }
        String referenceId = "legacy:" + candidate.getCredentialSource().name().toLowerCase() + ":" + provider;
        return ProviderCredentialRef.builder()
                .referenceId(referenceId)
                .credentialSource(candidate.getCredentialSource())
                .secretHint(credentialRedactor.toSecretHint(candidate.getApiKey()))
                .managed(false)
                .legacy(true)
                .attribute("provider", provider)
                .build();
    }

    /**
     * 统一处理 provider 规范名，避免 resolver 步骤中出现大小写漂移。
     */
    private static String normalizeProvider(String provider) {
        String canonical = ProviderNameAliases.canonicalize(provider);
        return canonical == null ? provider : canonical;
    }

    /**
     * 文本判空统一收敛到一个 helper，减少 resolver 合并阶段的重复分支。
     */
    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * 统一维护解析过程中的安全状态，避免把明文 secret 塞回 trace 或 safe ref。
     */
    private static final class ResolutionAccumulator {
        private final String provider;
        private final List<ProviderResolutionStep> steps = new java.util.ArrayList<>();
        private final Map<String, Object> rawSettings = new LinkedHashMap<>();
        private String baseUrl;
        private Boolean enabled;
        private ProviderCredentialRef credentialRef;
        private String runtimeApiKey;
        private CredentialSource runtimeSource;
        private String runtimeSecretHint;
        private boolean legacyUsed;
        private com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId profileId;
        private ProviderConfigScope resolvedScope;

        private ResolutionAccumulator(String provider) {
            this.provider = provider;
        }

        /**
         * 创建初始 accumulator，并把 provider 默认名先收敛为契约名称。
         */
        private static ResolutionAccumulator initialize(
                ProviderCredentialResolutionCommand command,
                ProviderResolutionConfig.LegacyPriority legacyPriority) {
            return new ResolutionAccumulator(normalizeProvider(command.getProvider()));
        }

        /**
         * 追加一步安全 trace，任何时候都只记录 hint 和引用，不记录明文 secret。
         */
        private void appendStep(
                String source,
                ProviderConfigScope scope,
                boolean matched,
                boolean selected,
                boolean legacy,
                String reason,
                CredentialSource credentialSource,
                String credentialRefId,
                String secretHint) {
            steps.add(ProviderResolutionStep.builder()
                    .order(steps.size() + 1)
                    .scope(scope)
                    .source(source)
                    .referenceId(profileId == null ? null : profileId.getValue())
                    .reason(reason)
                    .matched(matched)
                    .selected(selected)
                    .legacy(legacy)
                    .credentialSource(credentialSource)
                    .credentialRefId(credentialRefId)
                    .secretHint(secretHint)
                    .build());
        }

        /**
         * 判断是否已拿到可直接用于鉴权的 API Key，避免后续 resolver 覆盖前序高优结果。
         */
        private boolean hasUsableRuntimeCredential() {
            return runtimeApiKey != null && !runtimeApiKey.isBlank();
        }

        /**
         * 解析最终 credential source；优先反映真实运行时 secret 来源，其次回退到安全引用来源。
         */
        private CredentialSource resolveCredentialSource() {
            if (runtimeSource != null) {
                return runtimeSource;
            }
            return credentialRef == null ? CredentialSource.UNKNOWN : credentialRef.getCredentialSource();
        }

        /**
         * 最终 hint 优先取运行时 secret 的脱敏值，没有 secret 时回退安全引用摘要。
         */
        private String resolveSecretHint() {
            if (runtimeSecretHint != null) {
                return runtimeSecretHint;
            }
            return credentialRef == null ? null : credentialRef.getSecretHint();
        }
    }
}
