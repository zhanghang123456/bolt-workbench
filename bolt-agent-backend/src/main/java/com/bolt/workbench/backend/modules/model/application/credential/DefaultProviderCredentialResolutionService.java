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
    private final ProviderCredentialResolverProperties providerCredentialResolverProperties;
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
        applyProfileResolver(command, accumulator);
        applyEnvAndDefaultResolvers(command, accumulator);
        applyLegacyResolvers(command, accumulator);
        return finalizeResult(command, accumulator);
    }

    /**
     * profile 作为稳定安全引用来源优先执行；关闭时只记录跳过 trace，不触碰候选 profile。
     */
    private void applyProfileResolver(ProviderCredentialResolutionCommand command, ResolutionAccumulator accumulator) {
        if (!providerCredentialResolverProperties.isProfileEnabled()) {
            accumulator.appendStep("provider-profile", null, false, false, false, "disabled", null, null, null);
            return;
        }
        Optional<ProviderProfileResolution> profileResolution = providerProfileCredentialResolver.resolve(
                command.getProfileCandidates(),
                command.getProviderConfigRef());
        applyProfileResolution(profileResolution, accumulator);
    }

    /**
     * env/default 是自部署与本地 no-auth provider 的主路径，按契约先于 legacy 输入执行。
     */
    private void applyEnvAndDefaultResolvers(ProviderCredentialResolutionCommand command, ResolutionAccumulator accumulator) {
        if (providerCredentialResolverProperties.isEnvEnabled()) {
            applyCredentialResolver(command, accumulator, envCredentialResolver, "server-env", false);
        } else {
            accumulator.appendStep("server-env", null, false, false, false, "disabled", null, null, null);
        }
        if (providerCredentialResolverProperties.isDefaultEnabled()) {
            applyCredentialResolver(command, accumulator, providerDefaultCredentialResolver, "provider-default", false);
        } else {
            accumulator.appendStep("provider-default", null, false, false, false, "disabled", null, null, null);
        }
    }

    /**
     * 按配置开关执行 legacy resolver 链，顺序固定为 header/cookie/request-body 且不让明文泄露到 trace。
     */
    private void applyLegacyResolvers(ProviderCredentialResolutionCommand command, ResolutionAccumulator accumulator) {
        if (providerResolutionConfig.getLegacyPriority() == ProviderResolutionConfig.LegacyPriority.DISABLED) {
            return;
        }
        if (providerResolutionConfig.isAllowHeaderCredential()
                && providerCredentialResolverProperties.getLegacy().isHeaderEnabled()) {
            applyCredentialResolver(command, accumulator, headerCredentialResolver, "request-header", true);
        } else {
            accumulator.appendStep("request-header", null, false, false, true, "disabled", null, null, null);
        }
        if (providerResolutionConfig.isAllowCookieCredential()
                && providerCredentialResolverProperties.getLegacy().isCookieEnabled()) {
            applyCredentialResolver(command, accumulator, cookieCredentialResolver, "legacy-cookie", true);
        } else {
            accumulator.appendStep("legacy-cookie", null, false, false, true, "disabled", null, null, null);
        }
        if (providerResolutionConfig.isAllowRequestBodyCredential()
                && providerCredentialResolverProperties.getLegacy().isRequestBodyEnabled()) {
            applyCredentialResolver(command, accumulator, requestBodyCredentialResolver, "request-body", true);
        } else {
            accumulator.appendStep("request-body", null, false, false, true, "disabled", null, null, null);
        }
    }

    /**
     * 单个 resolver 命中后只合并安全字段，secret 仅保留在运行时 accumulator 中。
     */
    private void applyCredentialResolver(
            ProviderCredentialResolutionCommand command,
            ResolutionAccumulator accumulator,
            CredentialResolver resolver,
            String source,
            boolean legacy) {
        Optional<ProviderCredentialContext> optional = resolver.resolve(
                accumulator.provider,
                command.getRequestContext(),
                command.getRequestBody(),
                command.getRuntimeConfig());
        if (optional.isEmpty()) {
            accumulator.appendStep(source, null, false, false, legacy, "not-matched", null, null, null);
            return;
        }
        ProviderCredentialContext candidate = optional.get();
        ProviderCredentialRef syntheticRef = buildResolverRef(accumulator.provider, candidate, legacy);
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
            accumulator.legacyUsed = accumulator.legacyUsed || legacy;
        }
        boolean selected = syntheticRef != null && syntheticRef.equals(accumulator.credentialRef);
        accumulator.appendStep(
                source,
                null,
                true,
                selected,
                legacy,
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
        boolean resolved = accumulator.credentialRef != null || accumulator.hasUsableRuntimeCredential() || credentialOptional;
        return ProviderCredentialResolutionResult.builder()
                .provider(accumulator.provider)
                .profileId(accumulator.profileId)
                .baseUrl(accumulator.baseUrl)
                .enabled(accumulator.enabled)
                .credentialRef(accumulator.credentialRef)
                .runtimeCredential(runtimeCredential)
                .credentialSource(accumulator.resolveCredentialSource())
                .resolutionTrace(trace)
                .resolved(resolved)
                .credentialOptional(credentialOptional)
                .legacy(accumulator.legacyUsed)
                .rawSettings(accumulator.rawSettings)
                .build();
    }

    /**
     * 为 resolver 命中结果生成安全引用，供 trace 和后续运行时对象统一引用。
     */
    private ProviderCredentialRef buildResolverRef(String provider, ProviderCredentialContext candidate, boolean legacy) {
        if (candidate == null || candidate.getCredentialSource() == null) {
            return null;
        }
        String prefix = legacy ? "legacy" : "resolver";
        String referenceId = prefix + ":" + candidate.getCredentialSource().name().toLowerCase() + ":" + provider;
        return ProviderCredentialRef.builder()
                .referenceId(referenceId)
                .credentialSource(candidate.getCredentialSource())
                .secretHint(credentialRedactor.toSecretHint(candidate.getApiKey()))
                .managed(false)
                .legacy(legacy)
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
