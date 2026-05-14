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
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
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
    private final ProviderRuntimeResolutionService providerRuntimeResolutionService;
    private final ProviderModelFactoryRouter providerModelFactoryRouter;
    private final TokenLimitPolicy tokenLimitPolicy;
    private final ReasoningModelPolicy reasoningModelPolicy;
    private final LangChain4jLlmExecutor langChain4jLlmExecutor;
    private final LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor;

    public LlmCallApplicationService(
            ModelCatalogApplicationService modelCatalogApplicationService,
            ProviderRuntimeResolutionService providerRuntimeResolutionService,
            ProviderModelFactoryRouter providerModelFactoryRouter,
            TokenLimitPolicy tokenLimitPolicy,
            ReasoningModelPolicy reasoningModelPolicy,
            LangChain4jLlmExecutor langChain4jLlmExecutor) {
        this(
                modelCatalogApplicationService,
                providerRuntimeResolutionService,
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
        return execute(command, ProviderRuntimeUseCase.LLM_CALL);
    }

    /**
     * 允许其他低风险链路显式指定 use case，同时继续复用统一执行桥接。
     */
    public LlmExecutionResult execute(LlmExecutionCommand command, ProviderRuntimeUseCase useCase) {
        LlmExecutionCommand safeCommand = requireCommand(command);
        if (isStreaming(safeCommand.getOptions())) {
            throw new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "streamOutput=true is not supported by synchronous execute()");
        }
        return LlmExecutionResult.from(
                langChain4jLlmExecutor.execute(prepareExecution(safeCommand, useCase)),
                toResponseMetadata(safeCommand.getRequestContext()));
    }

    /**
     * streamOutput=true 时复用 prepareExecution，并把执行委托给流式 executor。
     */
    public Flux<String> stream(LlmExecutionCommand command) {
        return stream(command, ProviderRuntimeUseCase.LLM_CALL, null);
    }

    /**
     * 为需要 completion 元数据的调用方补充观察点，同时保持既有 Flux<String> 返回契约不变。
     */
    public Flux<String> stream(LlmExecutionCommand command, Consumer<LlmTextResult> completionConsumer) {
        return stream(command, ProviderRuntimeUseCase.LLM_CALL, completionConsumer);
    }

    /**
     * 允许其他调用方显式透传 use case，同时保持流式链路仍只暴露 Flux<String>。
     */
    public Flux<String> stream(
            LlmExecutionCommand command,
            ProviderRuntimeUseCase useCase,
            Consumer<LlmTextResult> completionConsumer) {
        return streamPreparedExecution(prepareExecution(requireCommand(command), useCase), completionConsumer);
    }

    /**
     * 允许上游在完成 preflight 后复用同一份 PreparedExecution，避免重复做 runtime 解析。
     */
    public Flux<String> streamPreparedExecution(
            PreparedExecution preparedExecution,
            Consumer<LlmTextResult> completionConsumer) {
        PreparedExecution safePreparedExecution = requirePreparedExecution(preparedExecution);
        if (!isStreaming(safePreparedExecution.getOptions())) {
            throw new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "streamOutput=true is required by streaming stream()");
        }
        if (langChain4jStreamingLlmExecutor == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "Streaming executor is not configured");
        }
        return langChain4jStreamingLlmExecutor.execute(
                safePreparedExecution,
                safeCompletionConsumer(completionConsumer));
    }

    /**
     * 为后续执行链路准备 provider、credential 与 LangChain4j model，先冻结共享桥接入口。
     */
    public PreparedExecution prepareExecution(LlmExecutionCommand command) {
        return prepareExecution(command, ProviderRuntimeUseCase.LLM_CALL);
    }

    /**
     * 允许非 llmcall 短链路复用同一桥接逻辑，但在 resolver 中保留独立 use case 语义。
     */
    public PreparedExecution prepareExecution(LlmExecutionCommand command, ProviderRuntimeUseCase useCase) {
        LlmExecutionCommand safeCommand = requireCommand(command);
        boolean streamOutput = isStreaming(safeCommand.getOptions());
        ResolvedModelBridge bridge = resolveBridge(
                safeCommand.getRequestContext(),
                safeCommand.getModelSelection(),
                safeCommand.getProviderName(),
                safeCommand.getRequestBodyApiKeys(),
                safeCommand.getProviderConfig(),
                streamOutput,
                useCase);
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
            boolean streamOutput,
            ProviderRuntimeUseCase useCase) {
        ModelSelection selection = requireSelection(requestedSelection, useCase);
        String selectionProvider = selection == null ? null : selection.getProvider();
        String providerName = firstNonBlank(requestedProviderName, selectionProvider);
        if (providerName == null) {
            throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
        }
        ModelSelection normalizedSelection = new ModelSelection(
                providerName,
                selection == null ? null : selection.getModel());
        ProviderRuntimeProfile runtimeProfile = resolveRuntimeProfile(
                requestContext,
                normalizedSelection,
                requestBodyApiKeys,
                providerConfig,
                streamOutput,
                useCase);
        ModelSelection resolvedSelection = new ModelSelection(runtimeProfile.getProvider(), runtimeProfile.getModel());
        ModelInfo modelInfo = resolveModelInfo(runtimeProfile, requestContext);
        validateStreaming(runtimeProfile, streamOutput);

        return ResolvedModelBridge.builder()
                .modelSelection(resolvedSelection)
                .modelInfo(modelInfo)
                .runtimeProfile(runtimeProfile)
                .chatModel(streamOutput ? null : providerModelFactoryRouter.createChatModel(runtimeProfile))
                .streamingChatModel(streamOutput ? providerModelFactoryRouter.createStreamingChatModel(runtimeProfile) : null)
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

    /**
     * 所有入口都先统一校验 command 非空，避免下游出现分散空指针。
     */
    private LlmExecutionCommand requireCommand(LlmExecutionCommand command) {
        return requireNonNull(command, "command is required");
    }

    /**
     * 统一校验 PreparedExecution 非空，避免 chat 等复用方把空桥接对象传入 executor。
     */
    private PreparedExecution requirePreparedExecution(PreparedExecution preparedExecution) {
        return requireNonNull(preparedExecution, "preparedExecution is required");
    }

    /**
     * 用户主链路 chat 必须显式选择模型；低风险工具链路允许 runtime profile defaultModel 兜底。
     */
    private ModelSelection requireSelection(ModelSelection selection, ProviderRuntimeUseCase useCase) {
        if (requiresExplicitModel(useCase) && (selection == null || isBlank(selection.getModel()))) {
            throw new BizException(ErrorCodes.INVALID_MODEL, "Model is required");
        }
        return selection;
    }

    private boolean requiresExplicitModel(ProviderRuntimeUseCase useCase) {
        return useCase == ProviderRuntimeUseCase.CHAT_STREAM;
    }

    /**
     * 优先沿用目录中的模型事实上限；目录缺失时回退到 runtime capability，保证 legacy 动态模型仍可执行。
     */
    private ModelInfo resolveModelInfo(ProviderRuntimeProfile runtimeProfile, RequestContext requestContext) {
        List<ModelInfo> models = modelCatalogApplicationService
                .getModelsByProvider(runtimeProfile.getProvider(), new ModelCatalogQuery(requestContext, false))
                .getModelList();
        ModelInfo matchedModel = models.stream()
                .filter(model -> runtimeProfile.getProvider().equals(model.getProvider()) && runtimeProfile.getModel().equals(model.getName()))
                .findFirst()
                .orElse(null);
        if (matchedModel != null) {
            return matchedModel;
        }
        Integer contextWindow = runtimeProfile.getCapability() == null ? null : runtimeProfile.getCapability().getContextWindow();
        Integer maxOutputTokens = runtimeProfile.getCapability() == null ? null : runtimeProfile.getCapability().getMaxOutputTokens();
        return new ModelInfo(
                runtimeProfile.getModel(),
                runtimeProfile.getModel(),
                runtimeProfile.getProvider(),
                contextWindow,
                maxOutputTokens);
    }

    /**
     * 对明确声明不支持流式的 runtime profile 立即失败，避免流式链路退化到运行期深处才报错。
     */
    private void validateStreaming(ProviderRuntimeProfile runtimeProfile, boolean streamOutput) {
        if (streamOutput
                && runtimeProfile.getCapability() != null
                && runtimeProfile.getCapability().getStreaming() == CapabilitySupport.UNSUPPORTED) {
            throw new BizException(
                    ErrorCodes.INVALID_PROVIDER,
                    "Provider does not support streaming chat model",
                    details("provider", runtimeProfile.getProvider(), "model", runtimeProfile.getModel()));
        }
    }

    /**
     * 统一构造 runtime resolver 命令，把 legacy request body 信息交给 T09 服务接管。
     */
    private ProviderRuntimeProfile resolveRuntimeProfile(
            RequestContext requestContext,
            ModelSelection selection,
            Map<String, String> requestBodyApiKeys,
            ProviderConfigRefDto providerConfig,
            boolean streamOutput,
            ProviderRuntimeUseCase useCase) {
        ProviderRuntimeResolutionResult resolutionResult = providerRuntimeResolutionService.resolve(ProviderRuntimeResolutionCommand.builder()
                .requestContext(requestContext)
                .modelSelection(selection)
                .providerConfigRef(providerConfig)
                .useCase(useCase)
                .capabilityRequirement(ModelCapabilityRequirement.builder()
                        .requiresStreaming(streamOutput)
                        .build())
                .requestBody(buildCredentialRequestBody(selection, requestBodyApiKeys, providerConfig))
                .build());
        return requireNonNull(
                resolutionResult == null ? null : resolutionResult.getRuntimeProfile(),
                "runtimeProfile is required");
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

    /**
     * streamOutput 缺省视为 false，保持 legacy llmcall 默认非流式行为。
     */
    private boolean isStreaming(LlmExecutionOptions options) {
        return options != null && options.streamOutputEnabled();
    }

    /**
     * provider 名称优先取显式值，再回退到解析链路传入的候选。
     */
    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (!isBlank(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * 文本判空统一收口，避免 provider/model fallback 出现分支漂移。
     */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 上游未提供 completion consumer 时返回空实现，避免流式 executor 反复判空。
     */
    private Consumer<LlmTextResult> safeCompletionConsumer(Consumer<LlmTextResult> completionConsumer) {
        return completionConsumer == null ? ignored -> {
        } : completionConsumer;
    }

    /**
     * legacy `/api/llmcall` 继续写回 traceId/requestId，保持旧前端错误与调试链路可见。
     */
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
        ModelSelection modelSelection;
        ModelInfo modelInfo;
        ProviderRuntimeProfile runtimeProfile;
        ChatModel chatModel;
        StreamingChatModel streamingChatModel;
    }
}
