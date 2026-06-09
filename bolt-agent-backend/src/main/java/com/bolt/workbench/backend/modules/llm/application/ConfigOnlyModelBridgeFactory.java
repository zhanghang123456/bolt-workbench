package com.bolt.workbench.backend.modules.llm.application;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.DefaultModelCapabilityApplicationService;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationService;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderEndpointResolver;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderResolutionTraceBuilder;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderFallbackPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRetryPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderTimeoutPolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jModelFactory;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jStreamingModelFactory;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 为新专用接口提供 config-only 的模型桥接，避免再次回流 legacy request/header/cookie 凭证。
 */
@Component
@RequiredArgsConstructor
public class ConfigOnlyModelBridgeFactory {

    private final ProviderApplicationService providerApplicationService;
    private final DefaultModelCapabilityApplicationService modelCapabilityApplicationService;
    private final ModelCapabilityValidationService modelCapabilityValidationService;
    private final ProviderEndpointResolver providerEndpointResolver;
    private final ProviderResolutionTraceBuilder providerResolutionTraceBuilder;
    private final LangChain4jModelFactory langChain4jModelFactory;
    private final LangChain4jStreamingModelFactory langChain4jStreamingModelFactory;

    /**
     * 只基于 provider registry、后端 YAML 配置/default credential 与静态能力事实准备桥接结果。
     */
    public LlmCallApplicationService.ResolvedModelBridge create(
            String requestedProvider,
            String requestedModel,
            boolean streamOutput,
            ProviderRuntimeUseCase useCase) {
        ModelProvider provider = resolveProvider(requestedProvider);
        String providerName = provider.name();
        String modelName = resolveModelName(provider, requestedModel);
        ProviderCredentialResolutionResult credentialResult =
                providerApplicationService.resolveCredential(providerName, null, java.util.Map.of());
        ModelCapabilityProfile capabilityProfile = modelCapabilityApplicationService.getCapability(providerName, modelName);
        ModelCapabilityValidationResult validationResult = modelCapabilityValidationService.validate(
                providerName,
                modelName,
                capabilityProfile,
                ModelCapabilityRequirement.builder().requiresStreaming(streamOutput).build(),
                null);
        validateStreaming(providerName, modelName, capabilityProfile, streamOutput);

        var runtimeProfileBuilder = ProviderRuntimeProfile.builder()
                .provider(providerName)
                .model(modelName)
                .resolvedScope(resolveScope(credentialResult))
                .endpoint(providerEndpointResolver.resolve(provider, credentialResult))
                .credentialRef(credentialResult.getCredentialRef())
                .runtimeCredential(credentialResult.getRuntimeCredential())
                .capability(capabilityProfile)
                .timeoutPolicy(ProviderTimeoutPolicy.builder().build())
                .retryPolicy(ProviderRetryPolicy.disabled())
                .fallbackPolicy(ProviderFallbackPolicy.disabled())
                .dynamicModelDiscoveryAllowed(Boolean.FALSE)
                .fallbackAllowed(Boolean.FALSE)
                .resolutionTrace(providerResolutionTraceBuilder.build(capabilityProfile, validationResult, credentialResult));
        credentialResult.getRawSettings().forEach(runtimeProfileBuilder::providerOption);
        ProviderRuntimeProfile runtimeProfile = runtimeProfileBuilder.build();
        ModelInfo modelInfo = resolveModelInfo(provider, modelName, capabilityProfile);

        return LlmCallApplicationService.ResolvedModelBridge.builder()
                .modelSelection(new ModelSelection(providerName, modelName))
                .modelInfo(modelInfo)
                .runtimeProfile(runtimeProfile)
                .chatModel(langChain4jModelFactory.createChatModel(runtimeProfile))
                .streamingChatModel(streamOutput ? langChain4jStreamingModelFactory.createStreamingChatModel(runtimeProfile) : null)
                .build();
    }

    /**
     * provider 未显式传入时退回 registry 默认值，保持新接口的可选 provider 契约。
     */
    private ModelProvider resolveProvider(String requestedProvider) {
        return hasText(requestedProvider)
                ? providerApplicationService.requireProvider(requestedProvider)
                : providerApplicationService.defaultProvider();
    }

    /**
     * model 未显式传入时优先使用 provider 静态目录中的首个模型，避免回退到 profile/defaultModel。
     */
    private String resolveModelName(ModelProvider provider, String requestedModel) {
        if (hasText(requestedModel)) {
            return requestedModel;
        }
        if (provider.staticModels() != null && !provider.staticModels().isEmpty()) {
            return requireText(provider.staticModels().getFirst().getName(), "default model is required");
        }
        throw new BizException(
                ErrorCodes.INVALID_MODEL,
                "Model is required",
                details("provider", provider.name(), "useCase", "config-only"));
    }

    /**
     * token limit 优先沿用静态目录事实；目录未覆盖时退回 capability 摘要补齐最小模型信息。
     */
    private ModelInfo resolveModelInfo(ModelProvider provider, String modelName, ModelCapabilityProfile capabilityProfile) {
        if (provider.staticModels() != null) {
            for (ModelInfo modelInfo : provider.staticModels()) {
                if (modelInfo != null && modelName.equals(modelInfo.getName())) {
                    return modelInfo;
                }
            }
        }
        return new ModelInfo(
                modelName,
                modelName,
                provider.name(),
                capabilityProfile == null ? null : capabilityProfile.getContextWindow(),
                capabilityProfile == null ? null : capabilityProfile.getMaxOutputTokens());
    }

    /**
     * 新流式接口在 preflight 阶段直接拦截明确不支持 streaming 的模型。
     */
    private void validateStreaming(
            String providerName,
            String modelName,
            ModelCapabilityProfile capabilityProfile,
            boolean streamOutput) {
        if (streamOutput
                && capabilityProfile != null
                && capabilityProfile.getStreaming() == CapabilitySupport.UNSUPPORTED) {
            throw new BizException(
                    ErrorCodes.INVALID_PROVIDER,
                    "Provider does not support streaming chat model",
                    details("provider", providerName, "model", modelName));
        }
    }

    /**
     * 没有 profile 参与时默认标记为 ENVIRONMENT，保持 runtime profile 语义完整。
     */
    private ProviderConfigScope resolveScope(ProviderCredentialResolutionResult credentialResult) {
        if (credentialResult == null
                || credentialResult.getResolutionTrace() == null
                || credentialResult.getResolutionTrace().getResolvedScope() == null) {
            return ProviderConfigScope.ENVIRONMENT;
        }
        return credentialResult.getResolutionTrace().getResolvedScope();
    }

    /**
     * 文本判空统一收敛，避免 provider/model fallback 分支出现漂移。
     */
    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
