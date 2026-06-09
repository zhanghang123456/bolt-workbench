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
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRetryPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderTimeoutPolicy;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 把 profile、credential、endpoint、capability 与校验结果收敛为统一 ProviderRuntimeProfile。
 */
@Service
@RequiredArgsConstructor
public class DefaultProviderRuntimeResolutionService implements ProviderRuntimeResolutionService {

    private final ProviderApplicationService providerApplicationService;
    private final ProviderEndpointResolver providerEndpointResolver;
    private final ProviderResolutionTraceBuilder providerResolutionTraceBuilder;
    private final ProviderCredentialResolutionService providerCredentialResolutionService;
    private final DefaultModelCapabilityApplicationService modelCapabilityApplicationService;
    private final ModelCapabilityValidationService modelCapabilityValidationService;

    /**
     * 统一解析 provider/model/config-only credential/capability，并返回可直接交给模型工厂的 runtime profile。
     */
    @Override
    public ProviderRuntimeResolutionResult resolve(ProviderRuntimeResolutionCommand command) {
        ProviderRuntimeResolutionCommand safeCommand = requireNonNull(command, "command is required");
        String providerName = resolveProviderName(safeCommand);
        ModelProvider provider = providerApplicationService.requireProvider(providerName);
        ProviderCredentialResolutionResult credentialResolutionResult = providerCredentialResolutionService.resolve(
                ProviderCredentialResolutionCommand.builder()
                        .provider(provider.name())
                        .requestContext(safeCommand.getRequestContext())
                        .runtimeConfig(provider.runtimeConfig())
                        .build());
        String modelName = resolveModelName(safeCommand.getModelSelection(), provider);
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
                .resolvedScope(resolveScope(credentialResolutionResult))
                .endpoint(providerEndpointResolver.resolve(provider, credentialResolutionResult))
                .credentialRef(credentialResolutionResult.getCredentialRef())
                .runtimeCredential(credentialResolutionResult.getRuntimeCredential())
                .capability(capabilityProfile)
                .timeoutPolicy(nullSafeTimeoutPolicy())
                .retryPolicy(ProviderRetryPolicy.disabled())
                .fallbackPolicy(ProviderFallbackPolicy.disabled())
                .dynamicModelDiscoveryAllowed(Boolean.FALSE)
                .fallbackAllowed(Boolean.FALSE)
                .resolutionTrace(providerResolutionTraceBuilder.build(
                        capabilityProfile,
                        validationResult,
                        credentialResolutionResult))
                .providerOptions(credentialResolutionResult.getRawSettings() == null
                        ? Map.of()
                        : Map.copyOf(credentialResolutionResult.getRawSettings()))
                .build();
        return ProviderRuntimeResolutionResult.builder()
                .runtimeProfile(runtimeProfile)
                .validationResult(validationResult)
                .build();
    }

    /**
     * provider 只允许来自 modelSelection，缺失时直接返回统一 invalid provider 错误。
     */
    private String resolveProviderName(ProviderRuntimeResolutionCommand command) {
        ModelSelection selection = command.getModelSelection();
        if (selection != null && selection.getProvider() != null && !selection.getProvider().isBlank()) {
            return selection.getProvider();
        }
        throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
    }

    /**
     * 模型优先取显式请求值，缺失时回退到静态目录首个模型。
     */
    private String resolveModelName(ModelSelection modelSelection, ModelProvider provider) {
        if (modelSelection != null && modelSelection.getModel() != null && !modelSelection.getModel().isBlank()) {
            return modelSelection.getModel();
        }
        if (provider.staticModels() != null && !provider.staticModels().isEmpty()) {
            return provider.staticModels().getFirst().getName();
        }
        throw new BizException(
                ErrorCodes.INVALID_MODEL,
                "Model is required",
                details("provider", provider.name()));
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
     * config-only 解析作用域只允许来自 credential trace，缺失时回退 ENVIRONMENT。
     */
    private ProviderConfigScope resolveScope(ProviderCredentialResolutionResult credentialResolutionResult) {
        if (credentialResolutionResult != null
                && credentialResolutionResult.getResolutionTrace() != null
                && credentialResolutionResult.getResolutionTrace().getResolvedScope() != null) {
            return credentialResolutionResult.getResolutionTrace().getResolvedScope();
        }
        return ProviderConfigScope.ENVIRONMENT;
    }

    /**
     * 当前阶段未配置超时时返回空对象占位，避免调用方误以为字段缺失代表解析失败。
     */
    private ProviderTimeoutPolicy nullSafeTimeoutPolicy() {
        return ProviderTimeoutPolicy.builder().build();
    }
}
