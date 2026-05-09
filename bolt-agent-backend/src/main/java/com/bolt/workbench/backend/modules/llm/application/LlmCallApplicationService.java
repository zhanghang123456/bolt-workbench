package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.ReasoningModelPolicy;
import com.bolt.workbench.backend.modules.llm.domain.TokenLimitPolicy;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.ProviderModelFactoryRouter;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;

/**
 * 统一负责 llm -> model 模块桥接，避免在 llm 内重复 provider/model/credential 解析逻辑。
 */
@Service
@RequiredArgsConstructor(onConstructor_ = @Autowired)
public class LlmCallApplicationService {

    private final ModelCatalogApplicationService modelCatalogApplicationService;
    private final ProviderApplicationService providerApplicationService;
    private final CompositeCredentialResolver compositeCredentialResolver;
    private final ProviderModelFactoryRouter providerModelFactoryRouter;
    private final TokenLimitPolicy tokenLimitPolicy;
    private final ReasoningModelPolicy reasoningModelPolicy;
    private final LangChain4jLlmExecutor langChain4jLlmExecutor;
    private final LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor;

    public LlmCallApplicationService(
            ModelCatalogApplicationService modelCatalogApplicationService,
            ProviderApplicationService providerApplicationService,
            CompositeCredentialResolver compositeCredentialResolver,
            ProviderModelFactoryRouter providerModelFactoryRouter,
            TokenLimitPolicy tokenLimitPolicy,
            ReasoningModelPolicy reasoningModelPolicy,
            LangChain4jLlmExecutor langChain4jLlmExecutor) {
        this(
                modelCatalogApplicationService,
                providerApplicationService,
                compositeCredentialResolver,
                providerModelFactoryRouter,
                tokenLimitPolicy,
                reasoningModelPolicy,
                langChain4jLlmExecutor,
                null);
    }

    /**
     * 非流式接口直接走同步 executor，并继续复用 prepareExecution 的桥接结果。
     */
    public LlmExecutionResult execute(LlmExecutionCommand command) {
        LlmExecutionCommand safeCommand = requireCommand(command);
        if (isStreaming(safeCommand.getOptions())) {
            throw new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "streamOutput=true is not supported by synchronous execute()");
        }
        return LlmExecutionResult.from(
                langChain4jLlmExecutor.execute(prepareExecution(safeCommand)),
                toResponseMetadata(safeCommand.getRequestContext()));
    }

    /**
     * streamOutput=true 时复用 prepareExecution，并把执行委托给流式 executor。
     */
    public Flux<String> stream(LlmExecutionCommand command) {
        return stream(command, null);
    }

    /**
     * 为需要 completion 元数据的调用方补充观察点，同时保持既有 Flux<String> 返回契约不变。
     */
    public Flux<String> stream(LlmExecutionCommand command, Consumer<LlmTextResult> completionConsumer) {
        LlmExecutionCommand safeCommand = requireCommand(command);
        if (!isStreaming(safeCommand.getOptions())) {
            throw new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "streamOutput=true is required by streaming stream()");
        }
        if (langChain4jStreamingLlmExecutor == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Streaming executor is not configured");
        }
        return langChain4jStreamingLlmExecutor.execute(prepareExecution(safeCommand), safeCompletionConsumer(completionConsumer));
    }

    /**
     * 为后续执行链路准备 provider、credential 与 LangChain4j model，先冻结共享桥接入口。
     */
    public PreparedExecution prepareExecution(LlmExecutionCommand command) {
        LlmExecutionCommand safeCommand = requireCommand(command);
        boolean streamOutput = isStreaming(safeCommand.getOptions());
        ResolvedModelBridge bridge = resolveBridge(
                safeCommand.getRequestContext(),
                safeCommand.getModelSelection(),
                safeCommand.getProviderName(),
                safeCommand.getRequestBodyApiKeys(),
                safeCommand.getProviderConfig(),
                streamOutput);
        return PreparedExecution.builder()
                .prompt(safeCommand.getPrompt())
                .bridge(bridge)
                .options(resolveFinalOptions(bridge.getModelInfo(), safeCommand.getOptions(), streamOutput))
                .build();
    }

    ResolvedModelBridge resolveBridge(
            RequestContext requestContext,
            ModelSelection requestedSelection,
            String requestedProviderName,
            Map<String, String> requestBodyApiKeys,
            ProviderConfigRefDto providerConfig,
            boolean streamOutput) {
        ModelSelection selection = requireSelection(requestedSelection);
        String providerName = firstNonBlank(requestedProviderName, selection.getProvider());
        if (providerName == null) {
            throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
        }

        ModelProvider provider = providerApplicationService.requireProvider(providerName);
        ModelSelection normalizedSelection = new ModelSelection(provider.name(), selection.getModel());
        ModelInfo modelInfo = resolveModelInfo(provider, normalizedSelection, requestContext);
        validateStreaming(provider, streamOutput);

        ProviderRuntimeConfig runtimeConfig = provider.runtimeConfig();
        ProviderCredentialContext credentialContext = compositeCredentialResolver.resolve(
                provider.name(),
                requestContext,
                buildCredentialRequestBody(normalizedSelection, requestBodyApiKeys, providerConfig),
                runtimeConfig);

        return ResolvedModelBridge.builder()
                .provider(provider)
                .modelSelection(normalizedSelection)
                .modelInfo(modelInfo)
                .runtimeConfig(runtimeConfig)
                .credentialContext(credentialContext)
                .chatModel(streamOutput ? null : providerModelFactoryRouter.createChatModel(normalizedSelection, credentialContext))
                .streamingChatModel(streamOutput ? providerModelFactoryRouter.createStreamingChatModel(normalizedSelection, credentialContext) : null)
                .build();
    }

    LlmExecutionOptions resolveFinalOptions(ModelInfo modelInfo, LlmExecutionOptions requestedOptions, boolean streamOutput) {
        TokenLimitPolicy.ResolvedTokenLimit resolvedTokenLimit = tokenLimitPolicy.validateAndResolve(modelInfo, requestedOptions);
        return reasoningModelPolicy.normalize(
                modelInfo == null ? null : modelInfo.getName(),
                resolvedTokenLimit,
                requestedOptions,
                streamOutput);
    }

    private LlmExecutionCommand requireCommand(LlmExecutionCommand command) {
        return requireNonNull(command, "command is required");
    }

    private ModelSelection requireSelection(ModelSelection selection) {
        if (selection == null || isBlank(selection.getModel())) {
            throw new BizException(ErrorCodes.INVALID_MODEL, "Model is required");
        }
        return selection;
    }

    private ModelInfo resolveModelInfo(ModelProvider provider, ModelSelection selection, RequestContext requestContext) {
        List<ModelInfo> models = modelCatalogApplicationService
                .getModelsByProvider(provider.name(), new ModelCatalogQuery(requestContext, false))
                .getModelList();
        ModelInfo matchedModel = models.stream()
                .filter(model -> provider.name().equals(model.getProvider()) && selection.getModel().equals(model.getName()))
                .findFirst()
                .orElse(null);
        if (matchedModel == null && !provider.capabilities().isSupportsDynamicModels()) {
            throw new BizException(
                    ErrorCodes.INVALID_MODEL,
                    "Model not found",
                    details("provider", provider.name(), "model", selection.getModel()));
        }
        return matchedModel != null
                ? matchedModel
                : new ModelInfo(selection.getModel(), selection.getModel(), provider.name(), null, null);
    }

    private void validateStreaming(ModelProvider provider, boolean streamOutput) {
        if (streamOutput && !provider.capabilities().isSupportsStreaming()) {
            throw new BizException(
                    ErrorCodes.INVALID_PROVIDER,
                    "Provider does not support streaming chat model",
                    details("provider", provider.name()));
        }
    }

    private Map<String, Object> buildCredentialRequestBody(
            ModelSelection selection,
            Map<String, String> requestBodyApiKeys,
            ProviderConfigRefDto providerConfig) {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("provider", selection.getProvider());
        requestBody.put("model", selection.getModel());
        requestBody.put("apiKeys", requestBodyApiKeys == null ? Map.of() : requestBodyApiKeys);
        if (providerConfig != null) {
            requestBody.put("providerConfig", providerConfig);
        }
        return requestBody;
    }

    private boolean isStreaming(LlmExecutionOptions options) {
        return options != null && options.streamOutputEnabled();
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (!isBlank(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private Consumer<LlmTextResult> safeCompletionConsumer(Consumer<LlmTextResult> completionConsumer) {
        return completionConsumer == null ? ignored -> {
        } : completionConsumer;
    }

    private CommonResponseMetadataDto toResponseMetadata(RequestContext requestContext) {
        if (requestContext == null) {
            return null;
        }
        return new CommonResponseMetadataDto(
                requestContext.getTraceId(),
                requestContext.getRequestId(),
                Map.of());
    }

    @Value
    @Builder
    public static class PreparedExecution {
        LlmPrompt prompt;
        LlmExecutionOptions options;
        ResolvedModelBridge bridge;
    }

    @Value
    @Builder
    public static class ResolvedModelBridge {
        ModelProvider provider;
        ModelSelection modelSelection;
        ModelInfo modelInfo;
        ProviderRuntimeConfig runtimeConfig;
        ProviderCredentialContext credentialContext;
        ChatModel chatModel;
        StreamingChatModel streamingChatModel;
    }
}
