package com.bolt.workbench.backend.modules.model.application.runtime;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.DefaultModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationService;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionService;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderFallbackPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRetryPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderTimeoutPolicy;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 把 profile、credential、endpoint、capability 与校验结果收敛为统一 ProviderRuntimeProfile。
 */
@Service
public class DefaultProviderRuntimeResolutionService implements ProviderRuntimeResolutionService {

    private final ProviderApplicationService providerApplicationService;
    private final ProviderProfileCandidateLoader providerProfileCandidateLoader;
    private final ProviderProfileSelector providerProfileSelector;
    private final ProviderEndpointResolver providerEndpointResolver;
    private final ProviderResolutionTraceBuilder providerResolutionTraceBuilder;
    private final ProviderCredentialResolutionService providerCredentialResolutionService;
    private final DefaultModelCapabilityApplicationService modelCapabilityApplicationService;
    private final ModelCapabilityValidationService modelCapabilityValidationService;

    public DefaultProviderRuntimeResolutionService(
            ProviderApplicationService providerApplicationService,
            ProviderProfileCandidateLoader providerProfileCandidateLoader,
            ProviderProfileSelector providerProfileSelector,
            ProviderEndpointResolver providerEndpointResolver,
            ProviderResolutionTraceBuilder providerResolutionTraceBuilder,
            ProviderCredentialResolutionService providerCredentialResolutionService,
            DefaultModelCapabilityApplicationService modelCapabilityApplicationService,
            ModelCapabilityValidationService modelCapabilityValidationService) {
        this.providerApplicationService = providerApplicationService;
        this.providerProfileCandidateLoader = providerProfileCandidateLoader;
        this.providerProfileSelector = providerProfileSelector;
        this.providerEndpointResolver = providerEndpointResolver;
        this.providerResolutionTraceBuilder = providerResolutionTraceBuilder;
        this.providerCredentialResolutionService = providerCredentialResolutionService;
        this.modelCapabilityApplicationService = modelCapabilityApplicationService;
        this.modelCapabilityValidationService = modelCapabilityValidationService;
    }

    /**
     * 统一解析 provider/model/profile/credential/capability，并返回可直接交给模型工厂的 runtime profile。
     */
    @Override
    public ProviderRuntimeResolutionResult resolve(ProviderRuntimeResolutionCommand command) {
        ProviderRuntimeResolutionCommand safeCommand = requireNonNull(command, "command is required");
        String providerName = resolveProviderName(safeCommand);
        ModelProvider provider = providerApplicationService.requireProvider(providerName);
        List<ProviderProfileCandidate> candidates = providerProfileCandidateLoader.load(safeCommand, provider.name());
        ProviderCredentialResolutionResult credentialResolutionResult = providerCredentialResolutionService.resolve(
                buildCredentialCommand(safeCommand, provider.name(), provider, candidates));
        ProviderProfile selectedProfile = providerProfileSelector.select(
                safeCommand.getProviderConfigRef(),
                candidates,
                credentialResolutionResult.getProfileId());
        String modelName = resolveModelName(safeCommand.getModelSelection(), selectedProfile, provider.name());
        ModelCapabilityProfile capabilityProfile = modelCapabilityApplicationService.getCapability(provider.name(), modelName);
        ModelCapabilityValidationResult validationResult = modelCapabilityValidationService.validate(
                provider.name(),
                modelName,
                capabilityProfile,
                safeCommand.getCapabilityRequirement(),
                safeCommand.getValidationMode());
        throwIfStrictCapabilityFailed(provider.name(), modelName, safeCommand, validationResult);

        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .provider(provider.name())
                .model(modelName)
                .profileId(selectedProfile == null ? credentialResolutionResult.getProfileId() : selectedProfile.getProfileId())
                .resolvedScope(resolveScope(selectedProfile, credentialResolutionResult))
                .endpoint(providerEndpointResolver.resolve(provider, selectedProfile, credentialResolutionResult))
                .credentialRef(credentialResolutionResult.getCredentialRef())
                .runtimeCredential(credentialResolutionResult.getRuntimeCredential())
                .capability(capabilityProfile)
                .timeoutPolicy(selectedProfile == null ? nullSafeTimeoutPolicy() : nullSafeTimeoutPolicy(selectedProfile.getTimeoutPolicy()))
                .retryPolicy(selectedProfile == null ? ProviderRetryPolicy.disabled() : nullSafeRetryPolicy(selectedProfile.getRetryPolicy()))
                .fallbackPolicy(selectedProfile == null ? ProviderFallbackPolicy.disabled() : nullSafeFallbackPolicy(selectedProfile.getFallbackPolicy()))
                .dynamicModelDiscoveryAllowed(selectedProfile == null || selectedProfile.getDynamicModelDiscoveryAllowed() == null
                        ? provider.capabilities() != null && provider.capabilities().isSupportsDynamicModels()
                        : selectedProfile.getDynamicModelDiscoveryAllowed())
                .fallbackAllowed(selectedProfile == null || selectedProfile.getFallbackAllowed() == null
                        ? Boolean.FALSE
                        : selectedProfile.getFallbackAllowed())
                .resolutionTrace(providerResolutionTraceBuilder.build(
                        selectedProfile,
                        capabilityProfile,
                        validationResult,
                        credentialResolutionResult))
                .providerOptions(mergeProviderOptions(selectedProfile, credentialResolutionResult))
                .build();
        return ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .validationResult(validationResult)
                .build();
    }

    /**
     * 组装 credential 子命令时透传候选与显式 profile 引用，避免下游重复解析上下文。
     */
    private ProviderCredentialResolutionCommand buildCredentialCommand(
            ProviderRuntimeResolutionCommand command,
            String provider,
            ModelProvider resolvedProvider,
            List<ProviderProfileCandidate> candidates) {
        return ProviderCredentialResolutionCommand.builder()
                .provider(provider)
                .requestContext(command.getRequestContext())
                .requestBody(command.getRequestBody() == null ? Map.of() : command.getRequestBody())
                .runtimeConfig(resolvedProvider.runtimeConfig())
                .profileCandidates(candidates == null
                        ? List.of()
                        : candidates.stream().map(ProviderProfileCandidate::getProfile).toList())
                .providerConfigRef(command.getProviderConfigRef())
                .build();
    }

    /**
     * provider 可以来自 modelSelection 或 providerConfigRef，缺失时直接返回统一 invalid provider 错误。
     */
    private String resolveProviderName(ProviderRuntimeResolutionCommand command) {
        ModelSelection selection = command.getModelSelection();
        if (selection != null && selection.getProvider() != null && !selection.getProvider().isBlank()) {
            return selection.getProvider();
        }
        ProviderConfigRefDto providerConfigRef = command.getProviderConfigRef();
        if (providerConfigRef != null && providerConfigRef.getProvider() != null && !providerConfigRef.getProvider().isBlank()) {
            return providerConfigRef.getProvider();
        }
        throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
    }

    /**
     * 模型优先取显式请求值，缺失时回退到所选 profile 的 defaultModel。
     */
    private String resolveModelName(ModelSelection modelSelection, ProviderProfile selectedProfile, String provider) {
        if (modelSelection != null && modelSelection.getModel() != null && !modelSelection.getModel().isBlank()) {
            return modelSelection.getModel();
        }
        if (selectedProfile != null && selectedProfile.getDefaultModel() != null && !selectedProfile.getDefaultModel().isBlank()) {
            return selectedProfile.getDefaultModel();
        }
        throw new BizException(
                ErrorCodes.INVALID_MODEL,
                "Model is required",
                details("provider", provider));
    }

    /**
     * strict 模式下 capability 违例必须统一失败，warn/off 则保留在结果对象中供上层消费。
     */
    private void throwIfStrictCapabilityFailed(
            String provider,
            String model,
            ProviderRuntimeResolutionCommand command,
            ModelCapabilityValidationResult validationResult) {
        if (validationResult == null || !validationResult.hasViolations()) {
            return;
        }
        if (modelCapabilityValidationService.resolveMode(command.getValidationMode())
                != com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationMode.STRICT) {
            return;
        }
        throw new BizException(
                ModelCapabilityValidationService.CAPABILITY_VIOLATION_CODE,
                "Model capability requirement not satisfied",
                details(
                        "provider", provider,
                        "model", model,
                        "useCase", command.getUseCase() == null ? null : command.getUseCase().name(),
                        "violations", validationResult.getViolations()));
    }

    /**
     * 未选中 profile 时尽量从 credential trace 推断解析作用域，避免 runtime profile 出现空 scope。
     */
    private ProviderConfigScope resolveScope(
            ProviderProfile selectedProfile,
            ProviderCredentialResolutionResult credentialResolutionResult) {
        if (selectedProfile != null) {
            return selectedProfile.getScope();
        }
        if (credentialResolutionResult != null
                && credentialResolutionResult.getResolutionTrace() != null
                && credentialResolutionResult.getResolutionTrace().getResolvedScope() != null) {
            return credentialResolutionResult.getResolutionTrace().getResolvedScope();
        }
        return ProviderConfigScope.ENVIRONMENT;
    }

    /**
     * providerOptions 合并 profile 安全配置与解析阶段透出的安全 raw settings，不纳入明文 credential。
     */
    private Map<String, Object> mergeProviderOptions(
            ProviderProfile selectedProfile,
            ProviderCredentialResolutionResult credentialResolutionResult) {
        LinkedHashMap<String, Object> merged = new LinkedHashMap<>();
        if (selectedProfile != null && selectedProfile.getProviderOptions() != null) {
            merged.putAll(selectedProfile.getProviderOptions());
        }
        if (credentialResolutionResult != null && credentialResolutionResult.getRawSettings() != null) {
            merged.putAll(credentialResolutionResult.getRawSettings());
        }
        return merged;
    }

    /**
     * 空 retry policy 统一回退到显式 disabled，避免调用方把 null 和关闭语义混用。
     */
    private ProviderRetryPolicy nullSafeRetryPolicy(ProviderRetryPolicy retryPolicy) {
        return retryPolicy == null ? ProviderRetryPolicy.disabled() : retryPolicy;
    }

    /**
     * 空 timeout policy 回退到空对象，占位表达“未配置”而不是“解析失败”。
     */
    private ProviderTimeoutPolicy nullSafeTimeoutPolicy(ProviderTimeoutPolicy timeoutPolicy) {
        return timeoutPolicy == null ? ProviderTimeoutPolicy.builder().build() : timeoutPolicy;
    }

    /**
     * 空 fallback policy 统一回退到显式 disabled，保证 runtime profile 字段稳定。
     */
    private ProviderFallbackPolicy nullSafeFallbackPolicy(ProviderFallbackPolicy fallbackPolicy) {
        return fallbackPolicy == null ? ProviderFallbackPolicy.disabled() : fallbackPolicy;
    }

    /**
     * 当前阶段未配置超时时返回空对象占位，避免调用方误以为字段缺失代表解析失败。
     */
    private ProviderTimeoutPolicy nullSafeTimeoutPolicy() {
        return ProviderTimeoutPolicy.builder().build();
    }
}
