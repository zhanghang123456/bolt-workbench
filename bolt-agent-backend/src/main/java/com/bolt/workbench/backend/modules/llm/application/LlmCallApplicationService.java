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
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.NativeToolCallEvent;
import com.bolt.workbench.backend.modules.llm.infrastructure.providerstream.DeepseekStreamNormalizer;
import com.bolt.workbench.backend.modules.llm.infrastructure.providerstream.ProviderStreamClient;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogApplicationService;
import com.bolt.workbench.backend.modules.model.application.ModelCatalogQuery;
import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityRequirement;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecordCommand;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationRecorder;
import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationUsage;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionCommand;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeResolutionService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jModelFactory;
import com.bolt.workbench.backend.modules.model.infrastructure.langchain4j.LangChain4jStreamingModelFactory;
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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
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
    private final LangChain4jModelFactory langChain4jModelFactory;
    private final LangChain4jStreamingModelFactory langChain4jStreamingModelFactory;
    private final TokenLimitPolicy tokenLimitPolicy;
    private final ReasoningModelPolicy reasoningModelPolicy;
    private final LangChain4jLlmExecutor langChain4jLlmExecutor;
    private final LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor;
    private final ProviderInvocationRecorder providerInvocationRecorder;
    /** T05：raw SSE v2 链路的 provider client，未注入时保留既有 LangChain4j 文本流降级。 */
    private ProviderStreamClient providerStreamClient;
    /** T05：将 provider raw SSE 归一化为内部 LlmStreamEvent，避免 chat 层接触 raw JSON。 */
    private DeepseekStreamNormalizer deepseekStreamNormalizer;

    public LlmCallApplicationService(
            ModelCatalogApplicationService modelCatalogApplicationService,
            ProviderRuntimeResolutionService providerRuntimeResolutionService,
            LangChain4jModelFactory langChain4jModelFactory,
            LangChain4jStreamingModelFactory langChain4jStreamingModelFactory,
            TokenLimitPolicy tokenLimitPolicy,
            ReasoningModelPolicy reasoningModelPolicy,
            LangChain4jLlmExecutor langChain4jLlmExecutor) {
        this(
                modelCatalogApplicationService,
                providerRuntimeResolutionService,
                langChain4jModelFactory,
                langChain4jStreamingModelFactory,
                tokenLimitPolicy,
                reasoningModelPolicy,
                langChain4jLlmExecutor,
                null,
                ProviderInvocationRecorder.noop());
    }

    public LlmCallApplicationService(
            ModelCatalogApplicationService modelCatalogApplicationService,
            ProviderRuntimeResolutionService providerRuntimeResolutionService,
            LangChain4jModelFactory langChain4jModelFactory,
            LangChain4jStreamingModelFactory langChain4jStreamingModelFactory,
            TokenLimitPolicy tokenLimitPolicy,
            ReasoningModelPolicy reasoningModelPolicy,
            LangChain4jLlmExecutor langChain4jLlmExecutor,
            LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor) {
        this(
                modelCatalogApplicationService,
                providerRuntimeResolutionService,
                langChain4jModelFactory,
                langChain4jStreamingModelFactory,
                tokenLimitPolicy,
                reasoningModelPolicy,
                langChain4jLlmExecutor,
                langChain4jStreamingLlmExecutor,
                ProviderInvocationRecorder.noop());
    }

    /**
     * 可选注入 raw SSE client；测试或未配置 providerstream 时不会影响 legacy 文本流路径。
     */
    @Autowired(required = false)
    public void setProviderStreamClient(ProviderStreamClient providerStreamClient) {
        this.providerStreamClient = providerStreamClient;
    }

    /**
     * 可选注入 DeepSeek normalizer；chat v2 通过它消费 T04 的 LlmStreamEvent。
     */
    @Autowired(required = false)
    public void setDeepseekStreamNormalizer(DeepseekStreamNormalizer deepseekStreamNormalizer) {
        this.deepseekStreamNormalizer = deepseekStreamNormalizer;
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
        ProviderInvocationAttempt attempt = beginInvocation(safeCommand, useCase);
        try {
            PreparedExecution preparedExecution = prepareExecution(safeCommand, useCase);
            attempt = beginInvocation(preparedExecution);
            LlmTextResult textResult = langChain4jLlmExecutor.execute(preparedExecution);
            providerInvocationRecorder.recordSuccess(
                    attempt,
                    toInvocationUsage(textResult == null ? null : textResult.getUsage()),
                    textResult == null ? Map.of() : textResult.getProviderMetadata());
            return LlmExecutionResult.from(textResult, toResponseMetadata(safeCommand.getRequestContext()));
        } catch (Throwable error) {
            providerInvocationRecorder.recordFailure(attempt, error);
            throw error;
        }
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
        return streamPreparedExecution(preparedExecution, completionConsumer, null);
    }

    /**
     * T05 typed SSE v2 主链路：优先消费 provider raw SSE normalizer，降级时仅把既有文本 token 包装为 TEXT_DELTA。
     */
    public Flux<LlmStreamEvent> streamPreparedEvents(PreparedExecution preparedExecution) {
        PreparedExecution safePreparedExecution = requirePreparedExecution(preparedExecution);
        if (providerStreamClient != null && deepseekStreamNormalizer != null) {
            return deepseekStreamNormalizer.normalize(providerStreamClient.stream(safePreparedExecution));
        }
        return streamPreparedExecution(safePreparedExecution, null)
                .map(LlmStreamEvent::textDelta);
    }

    /**
     * Chat 主链路复用同一 PreparedExecution，同时观察终态 native tool calls，避免上层直接接触 LangChain4j。
     */
    public Flux<String> streamPreparedExecution(
            PreparedExecution preparedExecution,
            Consumer<LlmTextResult> completionConsumer,
            Consumer<NativeToolCallEvent> toolCallConsumer) {
        PreparedExecution safePreparedExecution = requirePreparedExecution(preparedExecution);
        ProviderInvocationAttempt attempt = beginInvocation(safePreparedExecution);
        try {
            if (!isStreaming(safePreparedExecution.getOptions())) {
                throw new BizException(
                        ErrorCodes.INVALID_REQUEST,
                        "streamOutput=true is required by streaming stream()");
            }
            AtomicBoolean recorded = new AtomicBoolean(false);
            AtomicInteger toolCallCount = new AtomicInteger(0);
            Consumer<NativeToolCallEvent> observedToolCallConsumer = toolCall -> {
                if (toolCall != null) {
                    toolCallCount.incrementAndGet();
                }
                safeToolCallConsumer(toolCallConsumer).accept(toolCall);
            };
            if (shouldUseSynchronousNativeToolFallback(safePreparedExecution)) {
                return Flux.defer(() -> executeNativeToolsSynchronously(
                        safePreparedExecution,
                        completionConsumer,
                        observedToolCallConsumer,
                        attempt,
                        recorded,
                        toolCallCount));
            }
            if (langChain4jStreamingLlmExecutor == null) {
                throw new BizException(ErrorCodes.INVALID_REQUEST, "Streaming executor is not configured");
            }
            return langChain4jStreamingLlmExecutor.execute(
                            safePreparedExecution,
                            completion -> {
                                safeCompletionConsumer(completionConsumer).accept(completion);
                                if (recorded.compareAndSet(false, true)) {
                                    providerInvocationRecorder.recordSuccess(
                                            attempt,
                                            toInvocationUsage(completion == null ? null : completion.getUsage()),
                                            completionMetadata(completion, safePreparedExecution, toolCallCount.get()));
                                }
                            },
                            observedToolCallConsumer)
                    .doOnError(error -> {
                        if (recorded.compareAndSet(false, true)) {
                            providerInvocationRecorder.recordFailure(attempt, error);
                        }
                    });
        } catch (Throwable error) {
            providerInvocationRecorder.recordFailure(attempt, error);
            throw error;
        }
    }


    /**
     * DeepSeek can return native tool calls through the non-streaming OpenAI-compatible API, while its streaming
     * response may be parsed by LangChain4j as ordinary text. For native ProjectAction mode, prefer synchronous
     * tool-call completion and keep the outer SSE contract by emitting ProjectAction events after completion.
     */
    private boolean shouldUseSynchronousNativeToolFallback(PreparedExecution preparedExecution) {
        return preparedExecution != null
                && preparedExecution.getOptions() != null
                && preparedExecution.getOptions().nativeToolModeEnabled()
                && preparedExecution.getBridge() != null
                && preparedExecution.getBridge().getChatModel() != null;
    }

    private Flux<String> executeNativeToolsSynchronously(
            PreparedExecution preparedExecution,
            Consumer<LlmTextResult> completionConsumer,
            Consumer<NativeToolCallEvent> toolCallConsumer,
            ProviderInvocationAttempt attempt,
            AtomicBoolean recorded,
            AtomicInteger toolCallCount) {
        try {
            LlmTextResult completion = langChain4jLlmExecutor.execute(preparedExecution, toolCallConsumer);
            safeCompletionConsumer(completionConsumer).accept(completion);
            if (recorded.compareAndSet(false, true)) {
                providerInvocationRecorder.recordSuccess(
                        attempt,
                        toInvocationUsage(completion == null ? null : completion.getUsage()),
                        completionMetadata(completion, preparedExecution, toolCallCount.get()));
            }
            String text = completion == null ? null : completion.getText();
            return text == null || text.isEmpty() ? Flux.empty() : Flux.just(text);
        } catch (Throwable error) {
            if (recorded.compareAndSet(false, true)) {
                providerInvocationRecorder.recordFailure(attempt, error);
            }
            return Flux.error(error);
        }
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
        // T07 native tool calling 灰度阶段：仅在原 options 明示启用 native 模式时透传到 PreparedExecution，保持其他路径语义不变。
        Boolean preparedNativeToolMode = safeCommand.getOptions() != null && safeCommand.getOptions().nativeToolModeEnabled()
                ? Boolean.TRUE
                : null;
        return PreparedExecution.builder()
                .requestContext(safeCommand.getRequestContext())
                .useCase(useCase)
                .prompt(safeCommand.getPrompt())
                .bridge(bridge)
                .options(resolveFinalOptions(bridge.getModelInfo(), safeCommand.getOptions(), streamOutput))
                .nativeToolMode(preparedNativeToolMode)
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
                .chatModel(langChain4jModelFactory.createChatModel(runtimeProfile))
                .streamingChatModel(streamOutput ? langChain4jStreamingModelFactory.createStreamingChatModel(runtimeProfile) : null)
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
     * preflight 前的失败只能使用请求中的 provider/model 候选，严禁读取任何明文凭据。
     */
    private ProviderInvocationAttempt beginInvocation(LlmExecutionCommand command, ProviderRuntimeUseCase useCase) {
        return providerInvocationRecorder.begin(ProviderInvocationRecordCommand.builder()
                .traceId(command.getRequestContext() == null ? null : command.getRequestContext().getTraceId())
                .runId(command.getRequestContext() == null ? null : command.getRequestContext().getRequestId())
                .conversationId(command.getRequestContext() == null ? null : command.getRequestContext().getConversationId())
                .useCase(useCase)
                .provider(firstNonBlank(
                        command.getProviderName(),
                        command.getModelSelection() == null ? null : command.getModelSelection().getProvider()))
                .model(command.getModelSelection() == null ? null : command.getModelSelection().getModel())
                .metadata("streamOutput", isStreaming(command.getOptions()))
                .build());
    }

    /**
     * runtime profile 是调用审计的首选事实来源，只提取安全摘要字段。
     */
    private ProviderInvocationAttempt beginInvocation(PreparedExecution preparedExecution) {
        ProviderRuntimeProfile runtimeProfile = preparedExecution.getBridge() == null ? null : preparedExecution.getBridge().getRuntimeProfile();
        return providerInvocationRecorder.begin(ProviderInvocationRecordCommand.builder()
                .traceId(preparedExecution.getRequestContext() == null ? null : preparedExecution.getRequestContext().getTraceId())
                .runId(preparedExecution.getRequestContext() == null ? null : preparedExecution.getRequestContext().getRequestId())
                .conversationId(preparedExecution.getRequestContext() == null ? null : preparedExecution.getRequestContext().getConversationId())
                .useCase(preparedExecution.getUseCase())
                .provider(runtimeProfile == null ? null : runtimeProfile.getProvider())
                .model(runtimeProfile == null ? null : runtimeProfile.getModel())
                .metadata(runtimeMetadata(preparedExecution, runtimeProfile, isStreaming(preparedExecution.getOptions())))
                .build());
    }

    private Map<String, Object> runtimeMetadata(PreparedExecution preparedExecution, ProviderRuntimeProfile runtimeProfile, boolean streamOutput) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("streamOutput", streamOutput);
        if (runtimeProfile == null) {
            appendNativeToolInvocationMetadata(metadata, preparedExecution);
            return metadata;
        }
        metadata.put("provider", runtimeProfile.getProvider());
        metadata.put("model", runtimeProfile.getModel());
        metadata.put("profileId", runtimeProfile.getProfileId() == null ? null : runtimeProfile.getProfileId().getValue());
        metadata.put("credentialSource", runtimeProfile.getCredentialRef() == null ? null : runtimeProfile.getCredentialRef().getCredentialSource());
        metadata.put("legacyUsed", runtimeProfile.usesLegacyResolution());
        appendNativeToolInvocationMetadata(metadata, preparedExecution);
        return metadata;
    }

    /**
     * completion metadata 只保存 finish/usage/tool 摘要，不保存 provider 原始响应或 tool arguments。
     */
    private Map<String, Object> completionMetadata(
            LlmTextResult completion,
            PreparedExecution preparedExecution,
            int toolCallCount) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (completion != null && completion.getProviderMetadata() != null) {
            metadata.putAll(completion.getProviderMetadata());
        }
        putIfPresent(metadata, "finishReason", completion == null ? null : completion.getFinishReason());
        putIfPresent(metadata, "toolCallCount", toolCallCount);
        putIfPresent(metadata, "usage", usageMetadata(completion == null ? null : completion.getUsage()));
        appendNativeToolInvocationMetadata(metadata, preparedExecution);
        return metadata;
    }

    /**
     * begin/success 两处共用 native tool 观测字段，便于 runId 下定位 schema hash 与 strict 状态。
     */
    private void appendNativeToolInvocationMetadata(Map<String, Object> metadata, PreparedExecution preparedExecution) {
        LlmExecutionOptions options = preparedExecution == null ? null : preparedExecution.getOptions();
        if (options == null || !options.nativeToolModeEnabled()) {
            return;
        }
        putIfPresent(metadata, "nativeToolMode", true);
        putIfPresent(metadata, "toolSchemaHash", options.getNativeToolSchemaHash());
        putIfPresent(metadata, "strictStatus", options.getNativeToolStrictStatus());
    }

    /**
     * usage 以数字摘要写入 metadata，完整 usage 仍由独立 usage 字段持久化。
     */
    private Map<String, Object> usageMetadata(com.bolt.workbench.backend.modules.llm.domain.LlmUsage usage) {
        if (usage == null) {
            return null;
        }
        Map<String, Object> metadata = new LinkedHashMap<>();
        putIfPresent(metadata, "inputTokens", usage.getInputTokens());
        putIfPresent(metadata, "outputTokens", usage.getOutputTokens());
        putIfPresent(metadata, "totalTokens", usage.getTotalTokens());
        return metadata;
    }

    private Consumer<NativeToolCallEvent> safeToolCallConsumer(Consumer<NativeToolCallEvent> toolCallConsumer) {
        return toolCallConsumer == null ? ignored -> {
        } : toolCallConsumer;
    }

    private void putIfPresent(Map<String, Object> metadata, String key, Object value) {
        if (value != null) {
            metadata.put(key, value);
        }
    }

    private ProviderInvocationUsage toInvocationUsage(com.bolt.workbench.backend.modules.llm.domain.LlmUsage usage) {
        if (usage == null) {
            return null;
        }
        return ProviderInvocationUsage.builder()
                .inputTokens(usage.getInputTokens())
                .outputTokens(usage.getOutputTokens())
                .totalTokens(usage.getTotalTokens())
                .build();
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
        RequestContext requestContext;
        ProviderRuntimeUseCase useCase;
        LlmPrompt prompt;
        LlmExecutionOptions options;
        ResolvedModelBridge bridge;
        /** T07 native tool calling 灰度透传位：null / false 为 legacy，true 走 native 路径。 */
        Boolean nativeToolMode;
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
