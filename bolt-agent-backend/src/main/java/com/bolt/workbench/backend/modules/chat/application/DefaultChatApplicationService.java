package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceSession;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ChatProjectActionStreamEmitter;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ChatProjectActionStreamEmitterFactory;
import com.bolt.workbench.backend.modules.chat.application.prompt.ChatMainPromptAdapter;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolGate;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolSelection;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolSpecificationMapper;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatRunRecorder;
import com.bolt.workbench.backend.modules.chat.application.progress.ChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.usage.ChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationApplicationService;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.application.persistence.ContextSnapshotRecorder;
import com.bolt.workbench.backend.modules.context.contract.dto.WorkspaceFileInputDto;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.domain.ContextMessageRole;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFile;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileType;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.agent.tool.ToolSpecification;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;

/**
 * 为 `/api/chat` 提供最小可运行的流式实现，后续阶段再替换为完整编排链路。
 */
@Service
@Slf4j
public class DefaultChatApplicationService implements ChatApplicationService {

    private static final ChatStreamPhase RESPONSE_PHASE = new ChatStreamPhase("response");
    private static final String RESPONSE_IN_PROGRESS = "Generating Response";
    private static final String RESPONSE_COMPLETE = "Response Generated";
    private static final String FINISH_REASON_PLACEHOLDER = "unknown";

    private final FakeChatStreamFactory fakeChatStreamFactory;
    private final ContextPreparationApplicationService contextPreparationApplicationService;
    private final LlmCallApplicationService llmCallApplicationService;
    private final ChatStreamEventMapper chatStreamEventMapper;
    private final ChatProgressCoordinator chatProgressCoordinator;
    private final ChatContinuationOrchestrator chatContinuationOrchestrator;
    private final ChatPersistenceOrchestrator chatPersistenceOrchestrator;
    private final ChatRunRecorder chatRunRecorder;
    private final ChatRunStateGateway chatRunStateGateway;
    private final ContextSnapshotRecorder contextSnapshotRecorder;
    private final ChatUsageAccumulator chatUsageAccumulator;
    private final ChatExceptionMapper chatExceptionMapper;
    private final com.bolt.workbench.backend.modules.context.application.ContextProperties contextProperties;
    private final ChatMainPromptAdapter chatMainPromptAdapter;
    private final boolean fakeStreamEnabled;
    private final Duration cancellationPollInterval;
    /**
     * ProjectAction v1 发射器工厂：T05 主链路接入点。
     * 关闭全部 feature flag 或非 build 模式时，工厂返回 disabled 发射器，行为与旧链路一致。
     */
    private final ChatProjectActionStreamEmitterFactory chatProjectActionStreamEmitterFactory;
    /**
     * T07 第二阶段：native tool calling 灰度闸门。
     * setter 注入，未注入或 flag 关闭时维持 T05 legacy normalize 行为。
     */
    private ChatNativeToolGate chatNativeToolGate;

    /**
     * T07 第三阶段子阶段 B：将 native tool 描述符映射为 LangChain4j ToolSpecification 的适配器。
     * setter 注入，未注入时主链路降级为仅保留判决日志，不写回 toolSpecifications。
     */
    private ProjectActionToolSpecificationMapper projectActionToolSpecificationMapper;

    /**
     * T05：保留 16 参重载供现有测试使用；不传入 ProjectAction 工厂时 emitter 走 disabled 分支，与旧链路等价。
     */
    public DefaultChatApplicationService(
            FakeChatStreamFactory fakeChatStreamFactory,
            ContextPreparationApplicationService contextPreparationApplicationService,
            LlmCallApplicationService llmCallApplicationService,
            ChatStreamEventMapper chatStreamEventMapper,
            ChatProgressCoordinator chatProgressCoordinator,
            ChatContinuationOrchestrator chatContinuationOrchestrator,
            ChatPersistenceOrchestrator chatPersistenceOrchestrator,
            ChatRunRecorder chatRunRecorder,
            ChatRunStateGateway chatRunStateGateway,
            ContextSnapshotRecorder contextSnapshotRecorder,
            ChatUsageAccumulator chatUsageAccumulator,
            ChatExceptionMapper chatExceptionMapper,
            com.bolt.workbench.backend.modules.context.application.ContextProperties contextProperties,
            @Value("${bolt.chat.fake-stream.enabled:false}") boolean fakeStreamEnabled,
            @Value("${bolt.chat.run-state.cancellation-poll-interval:300ms}") Duration cancellationPollInterval) {
        this(
                fakeChatStreamFactory,
                contextPreparationApplicationService,
                llmCallApplicationService,
                chatStreamEventMapper,
                chatProgressCoordinator,
                chatContinuationOrchestrator,
                chatPersistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                contextSnapshotRecorder,
                chatUsageAccumulator,
                chatExceptionMapper,
                contextProperties,
                fakeStreamEnabled,
                cancellationPollInterval,
                null);
    }

    public DefaultChatApplicationService(
            FakeChatStreamFactory fakeChatStreamFactory,
            ContextPreparationApplicationService contextPreparationApplicationService,
            LlmCallApplicationService llmCallApplicationService,
            ChatStreamEventMapper chatStreamEventMapper,
            ChatProgressCoordinator chatProgressCoordinator,
            ChatContinuationOrchestrator chatContinuationOrchestrator,
            ChatPersistenceOrchestrator chatPersistenceOrchestrator,
            ChatRunRecorder chatRunRecorder,
            ChatRunStateGateway chatRunStateGateway,
            ContextSnapshotRecorder contextSnapshotRecorder,
            ChatUsageAccumulator chatUsageAccumulator,
            ChatExceptionMapper chatExceptionMapper,
            com.bolt.workbench.backend.modules.context.application.ContextProperties contextProperties,
            @Value("${bolt.chat.fake-stream.enabled:false}") boolean fakeStreamEnabled,
            @Value("${bolt.chat.run-state.cancellation-poll-interval:300ms}") Duration cancellationPollInterval,
            ChatProjectActionStreamEmitterFactory chatProjectActionStreamEmitterFactory) {
        // T05：测试使用构造器补上 ProjectAction 工厂；其他参数全部透传给完整构造器，不动 prompt adapter。
        this(
                fakeChatStreamFactory,
                contextPreparationApplicationService,
                llmCallApplicationService,
                chatStreamEventMapper,
                chatProgressCoordinator,
                chatContinuationOrchestrator,
                chatPersistenceOrchestrator,
                chatRunRecorder,
                chatRunStateGateway,
                contextSnapshotRecorder,
                chatUsageAccumulator,
                chatExceptionMapper,
                contextProperties,
                fakeStreamEnabled,
                cancellationPollInterval,
                null,
                chatProjectActionStreamEmitterFactory);
    }

    @Autowired
    public DefaultChatApplicationService(
            FakeChatStreamFactory fakeChatStreamFactory,
            ContextPreparationApplicationService contextPreparationApplicationService,
            LlmCallApplicationService llmCallApplicationService,
            ChatStreamEventMapper chatStreamEventMapper,
            ChatProgressCoordinator chatProgressCoordinator,
            ChatContinuationOrchestrator chatContinuationOrchestrator,
            ChatPersistenceOrchestrator chatPersistenceOrchestrator,
            ChatRunRecorder chatRunRecorder,
            ChatRunStateGateway chatRunStateGateway,
            ContextSnapshotRecorder contextSnapshotRecorder,
            ChatUsageAccumulator chatUsageAccumulator,
            ChatExceptionMapper chatExceptionMapper,
            com.bolt.workbench.backend.modules.context.application.ContextProperties contextProperties,
            @Value("${bolt.chat.fake-stream.enabled:false}") boolean fakeStreamEnabled,
            @Value("${bolt.chat.run-state.cancellation-poll-interval:300ms}") Duration cancellationPollInterval,
            ObjectProvider<ChatMainPromptAdapter> chatMainPromptAdapterProvider,
            ChatProjectActionStreamEmitterFactory chatProjectActionStreamEmitterFactory) {
        this.fakeChatStreamFactory = fakeChatStreamFactory;
        this.contextPreparationApplicationService = contextPreparationApplicationService;
        this.llmCallApplicationService = llmCallApplicationService;
        this.chatStreamEventMapper = chatStreamEventMapper;
        this.chatProgressCoordinator = chatProgressCoordinator;
        this.chatContinuationOrchestrator = chatContinuationOrchestrator;
        this.chatPersistenceOrchestrator = chatPersistenceOrchestrator;
        this.chatRunRecorder = chatRunRecorder;
        this.chatRunStateGateway = chatRunStateGateway;
        this.contextSnapshotRecorder = contextSnapshotRecorder;
        this.chatUsageAccumulator = chatUsageAccumulator;
        this.chatExceptionMapper = chatExceptionMapper;
        this.contextProperties = contextProperties;
        this.chatMainPromptAdapter = chatMainPromptAdapterProvider == null ? null : chatMainPromptAdapterProvider.getIfAvailable();
        this.fakeStreamEnabled = fakeStreamEnabled;
        this.cancellationPollInterval = cancellationPollInterval;
        // T05：ProjectAction 发射器工厂为可选注入，为空时退化为 disabled 发射器，与旧链路等价。
        this.chatProjectActionStreamEmitterFactory = chatProjectActionStreamEmitterFactory;
    }

    /**
     * T07 第二阶段：setter 注入 native tool calling 灰度闸门，避免改动现有 3 个构造器签名。
     * 未注入时 selectNativeTools 强制返回 disabled，与 T05 legacy normalize 路径一致。
     */
    @Autowired(required = false)
    public void setChatNativeToolGate(ChatNativeToolGate chatNativeToolGate) {
        this.chatNativeToolGate = chatNativeToolGate;
    }

    /**
     * T07 第三阶段子阶段 B：setter 注入 ToolSpecification 适配器，保持构造器签名稳定。
     * 未注入时主链路仅记录灰度闸门决策，不向 LlmExecutionOptions 写回 toolSpecifications。
     */
    @Autowired(required = false)
    public void setProjectActionToolSpecificationMapper(ProjectActionToolSpecificationMapper projectActionToolSpecificationMapper) {
        this.projectActionToolSpecificationMapper = projectActionToolSpecificationMapper;
    }

    /**
     * fake 开关打开时回放固定协议流；真实模式桥接 llm streaming 并维持最小事件顺序。
     */
    @Override
    public Flux<StreamEventDto> stream(ChatExecutionCommand command) {
        if (fakeStreamEnabled) {
            return fakeChatStreamFactory.create(command);
        }
        return Mono.fromCallable(() -> chatPersistenceOrchestrator.begin(command))
                .doOnError(error -> log.warn("Chat persistence begin failed before stream events: {}", error.toString(), error))
                .defaultIfEmpty(ChatPersistenceSession.builder().build())
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(session -> createRealStream(command, session));
    }

    /**
     * 先完成 llm preflight，再输出 response/token/done，确保流前错误不会变成 started 后失败。
     */
    private Flux<StreamEventDto> createRealStream(ChatExecutionCommand command, ChatPersistenceSession persistenceSession) {
        String traceId = resolveTraceId(command);
        ChatExecutionState executionState = createExecutionState(null);
        if (persistenceSession != null && persistenceSession.getRun() != null) {
            executionState.setRunId(ChatRunId.fromLong(persistenceSession.getRun().getId()));
        }
        markContextPreparingIfNeeded(command, executionState, traceId);
        ContextOutput contextOutput = prepareContext(command, traceId, persistenceSession, executionState);
        executionState.recordCompletion(
                executionState.getFinishReason(),
                chatUsageAccumulator.accumulate(executionState.getUsage(), contextOutput.accumulatedUsage()));
        Long contextSnapshotId;
        try {
            contextSnapshotId = tryPersistContextSnapshot(command, contextOutput.contextPreparationResult(), persistenceSession, executionState, traceId);
        } catch (Exception ex) {
            persistAbnormalTerminal(command, executionState, ex);
            throw ex;
        }
        bindContextSnapshotToSession(persistenceSession, contextSnapshotId);
        markContextPreparedIfNeeded(command, executionState, contextSnapshotId, traceId);
        LlmCallApplicationService.PreparedExecution preparedExecution;
        try {
            preparedExecution = prepareStreamingExecution(command, contextOutput, executionState, contextOutput.messages());
        } catch (Exception ex) {
            return emitPreflightError(traceId, command, executionState, ex);
        }
        // T05：创建 ProjectAction 发射器，为该次请求全程复用；flag/chatMode 不满足时工厂返回 disabled 发射器。
        ChatProjectActionStreamEmitter projectActionEmitter = createProjectActionEmitter(traceId, executionState, command);
        Flux<StreamEventDto> stream = Flux.concat(
                        Flux.fromIterable(contextOutput.prefixEvents()),
                        Flux.fromIterable(buildBeginMetadataEvents(traceId, persistenceSession, executionState)),
                        createResponseStartedEvent(traceId, executionState),
                        streamResponseSegments(
                                traceId,
                                command,
                                contextOutput.withContextSnapshotId(contextSnapshotId),
                                executionState,
                                contextOutput.messages(),
                                preparedExecution,
                                projectActionEmitter),
                        Flux.defer(() -> {
                            // 成功尾部先补发任何未关闭的 artifact close，保证不出现悬挂 open。
                            java.util.List<StreamEventDto> tail = new java.util.ArrayList<>(projectActionEmitter.closeOpenArtifacts());
                            tail.addAll(buildSuccessTailEvents(traceId, command, executionState));
                            return Flux.fromIterable(tail);
                        }))
                .onErrorResume(error -> handleStreamingError(traceId, command, executionState, projectActionEmitter, error));
        return withRunLock(executionState, stream);
    }

    /**
     * T05：依据 traceId/runId/chatMode 创建 ProjectAction 发射器；工厂未注入时退化为 disabled。
     */
    private ChatProjectActionStreamEmitter createProjectActionEmitter(
            String traceId,
            ChatExecutionState executionState,
            ChatExecutionCommand command) {
        if (chatProjectActionStreamEmitterFactory == null) {
            return ChatProjectActionStreamEmitter.disabled();
        }
        String emitterRunId = resolveRunId(executionState);
        if (emitterRunId == null) {
            emitterRunId = traceId;
        }
        String chatModeValue = com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode
                .resolveValue(command == null ? null : command.getChatMode());
        return chatProjectActionStreamEmitterFactory.create(traceId, emitterRunId, chatModeValue);
    }

    /**
     * 每一段 response 都复用同一条流与同一份 usage 状态，续写只追加消息不重复准备 context。
     */
    private Flux<StreamEventDto> streamResponseSegments(
            String traceId,
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            LlmCallApplicationService.PreparedExecution preparedExecution,
            ChatProjectActionStreamEmitter projectActionEmitter) {
        Flux<Long> cancellationSignal = createCancellationPollingSignal(executionState);
        StringBuilder assistantResponse = new StringBuilder();
        return llmCallApplicationService.streamPreparedExecution(
                        preparedExecution,
                        result -> recordSegmentCompletion(executionState, result))
                .map(token -> mapTokenEvent(traceId, token, executionState, assistantResponse))
                .takeUntilOther(cancellationSignal)
                // T05：本段 token 输出后、续写之前，基于 executionState 累计文本补发本段的 ProjectAction 事件（同一 emitter 跨段去重）。
                .concatWith(Flux.defer(() -> Flux.fromIterable(
                        projectActionEmitter.emit(safeAssistantContent(executionState)))))
                .concatWith(Flux.defer(() -> continueIfNecessary(
                        traceId,
                        command,
                        contextOutput,
                        executionState,
                        messages,
                        assistantResponse.toString(),
                        projectActionEmitter)));
    }

    /**
     * 读取 executionState 的 assistant 累计文本；未提供时退化为空串，避免 NPE。
     */
    private static String safeAssistantContent(ChatExecutionState executionState) {
        if (executionState == null) {
            return "";
        }
        String content = executionState.getAssistantContent();
        return content == null ? "" : content;
    }

    /**
     * runId 有效时在流开始前尝试加锁，并在 complete/error/cancel 三条路径尽力释放锁。
     */
    private Flux<StreamEventDto> withRunLock(ChatExecutionState executionState, Flux<StreamEventDto> stream) {
        String runId = resolveRunId(executionState);
        if (runId == null) {
            return stream;
        }
        Mono<String> lockResource = Mono.fromCallable(() -> {
                    if (chatRunStateGateway.tryAcquireLock(runId)) {
                        return runId;
                    }
                    throw new BizException(ErrorCodes.INVALID_REQUEST, "Chat run is already in progress");
                })
                .subscribeOn(Schedulers.boundedElastic());
        return Flux.usingWhen(
                lockResource,
                ignored -> stream,
                this::releaseRunLock,
                (ignored, error) -> releaseRunLock(ignored),
                this::releaseRunLock);
    }

    /**
     * 取消态轮询在 boundedElastic 上执行，避免在 token 事件路径进行阻塞式 Redis 调用。
     */
    private Flux<Long> createCancellationPollingSignal(ChatExecutionState executionState) {
        String runId = resolveRunId(executionState);
        if (runId == null) {
            return Flux.never();
        }
        return Flux.interval(cancellationPollInterval)
                .flatMap(tick -> Mono.fromCallable(() -> chatRunStateGateway.isCancelled(runId))
                        .subscribeOn(Schedulers.boundedElastic())
                        .flatMap(cancelled -> Boolean.TRUE.equals(cancelled)
                                ? Mono.<Long>error(new ChatRunCancelledException())
                                : Mono.empty()));
    }

    private Mono<Void> releaseRunLock(String runId) {
        return Mono.fromRunnable(() -> chatRunStateGateway.releaseLock(runId))
                .subscribeOn(Schedulers.boundedElastic())
                .then()
                .onErrorResume(error -> {
                    log.warn("Failed to release chat run lock, runId={}", runId, error);
                    return Mono.empty();
                });
    }

    private String resolveRunId(ChatExecutionState executionState) {
        if (executionState == null || executionState.getRunId() == null || executionState.getRunId().asLong() == null) {
            return null;
        }
        return String.valueOf(executionState.getRunId().asLong());
    }

    /**
     * 真实流命令始终沿用原 provider/model/options，仅替换当前段要发送给模型的消息列表。
     */
    private LlmExecutionCommand toLlmExecutionCommand(
            ChatExecutionCommand command,
            List<ChatMessage> messages,
            String contextBuffer,
            Long contextSnapshotId,
            ChatExecutionState executionState) {
        return LlmExecutionCommand.builder()
                .requestContext(command == null ? null : command.getRequestContext())
                .modelSelection(command == null ? null : command.getModelSelection())
                .providerName(command == null ? null : command.getProviderName())
                .prompt(toPrompt(command, messages, contextBuffer, contextSnapshotId, executionState))
                .options(LlmExecutionOptions.builder()
                        .streamOutput(true)
                        .build())
                .requestBodyApiKeys(command == null || command.getRequestBodyApiKeys() == null
                        ? Map.of()
                        : command.getRequestBodyApiKeys())
                .providerConfig(command == null ? null : command.getProviderConfig())
                .build();
    }

    /**
     * Chat 主链路统一以 CHAT_STREAM use case 先做 preflight，确保首个事件前已冻结 runtime profile。
     * T07 第二阶段：preflight 完成后立即裁决 native tool calling 灰度闸门，结果仅用于日志/未来 wiring，不影响本阶段执行路径。
     */
    private LlmCallApplicationService.PreparedExecution prepareStreamingExecution(
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatExecutionState executionState,
            List<ChatMessage> messages) {
        LlmCallApplicationService.PreparedExecution preparedExecution = llmCallApplicationService.prepareExecution(
                toLlmExecutionCommand(command, messages, contextOutput.contextBuffer(), contextOutput.contextSnapshotId(), executionState),
                ProviderRuntimeUseCase.CHAT_STREAM);
        applyRuntimeMetadata(executionState, preparedExecution);
        // T07：在主链路准备点选路 native vs legacy normalize，并在闸门开启时把 ToolSpecification 写回 LlmExecutionOptions。
        ChatNativeToolSelection nativeToolSelection = selectNativeToolSelection(preparedExecution);
        applyNativeToolWiring(preparedExecution, nativeToolSelection);
        // T07 Block 7：将 LlmExecutionOptions.nativeToolMode 同步到 ChatExecutionState，供后续 segment 直接判定。
        syncNativeToolModeToState(executionState, preparedExecution.getOptions());
        return preparedExecution;
    }

    /**
     * T07 第三阶段子阶段 B：闸门开启时将描述符映射为 ToolSpecification 写回 LlmExecutionOptions，
     * 并把 nativeToolMode 置为 true 供下游 LangChain4jMessageMapper 透传给 LLM。
     * mapper 未注入、options 为空或 specs 为空时都降级为不写回，保持 legacy normalize 路径可用。
     */
    private void applyNativeToolWiring(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            ChatNativeToolSelection selection) {
        if (preparedExecution == null || selection == null || !selection.isNativeEnabled()) {
            return;
        }
        if (projectActionToolSpecificationMapper == null) {
            log.warn("[T07] ProjectActionToolSpecificationMapper not injected, skipping native tool wiring");
            return;
        }
        LlmExecutionOptions options = preparedExecution.getOptions();
        if (options == null) {
            return;
        }
        List<ToolSpecification> specs = projectActionToolSpecificationMapper.toSpecifications(selection.getToolDescriptors());
        if (specs == null || specs.isEmpty()) {
            return;
        }
        options.setToolSpecifications(specs);
        options.setNativeToolMode(true);
    }

    /**
     * T07 Block 7：将 native tool calling 启用状态从 options 同步到 ChatExecutionState，
     * 仅在 enabled=true 时置位，避免覆盖已启用的状态；null / legacy 路径保持不变。
     * 提升为包可见静态以便单测独立验证，不拼拼依赖主服务实例。
     */
    static boolean syncNativeToolModeToState(ChatExecutionState executionState, LlmExecutionOptions options) {
        if (executionState == null) {
            return false;
        }
        boolean enabled = options != null && options.nativeToolModeEnabled();
        if (enabled) {
            executionState.setNativeToolModeEnabled(true);
        }
        return enabled;
    }

    /**
     * 从 PreparedExecution 中取出 capability profile，交由 ChatNativeToolGate 裁决；
     * 未注入 gate、profile 缺失或非 SUPPORTED 时统一回退到 T05 legacy normalize 路径。
     */
    private ChatNativeToolSelection selectNativeToolSelection(LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (chatNativeToolGate == null) {
            return ChatNativeToolSelection.disabled();
        }
        ModelCapabilityProfile capability = preparedExecution == null
                || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getRuntimeProfile() == null
                ? null
                : preparedExecution.getBridge().getRuntimeProfile().getCapability();
        ChatNativeToolSelection selection = chatNativeToolGate.select(capability);
        if (selection.isNativeEnabled()) {
            log.info("ProjectAction native tool calling gate=open, descriptors={}", selection.getToolDescriptors().size());
        } else if (log.isDebugEnabled()) {
            log.debug("ProjectAction native tool calling gate=closed, falling back to legacy normalize");
        }
        return selection;
    }

    private void recordSegmentCompletion(ChatExecutionState executionState, LlmTextResult result) {
        executionState.recordResponseSegment();
        executionState.recordCompletion(
                new ChatFinishReason(normalizeFinishReason(result == null ? null : result.getFinishReason())),
                chatUsageAccumulator.accumulate(
                        executionState.getUsage(),
                        result == null ? null : result.getUsage()));
    }

    /**
     * contextBuffer 会先注入到系统提示，再把消息压缩为文本 prompt，保持上下文先于正文进入模型。
     */
    private LlmPrompt toPrompt(
            ChatExecutionCommand command,
            List<ChatMessage> messages,
            String contextBuffer,
            Long contextSnapshotId,
            ChatExecutionState executionState) {
        StringBuilder systemBuilder = new StringBuilder();
        appendLine(systemBuilder, contextBuffer);
        List<LlmPromptMessage> promptMessages = new ArrayList<>();
        if (messages != null) {
            for (ChatMessage message : messages) {
                appendPromptMessage(systemBuilder, promptMessages, message);
            }
        }
        String legacySystemPrompt = blankToNull(systemBuilder.toString());
        String systemPrompt = chatMainPromptAdapter == null
                ? legacySystemPrompt
                : chatMainPromptAdapter.renderSystemPrompt(command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
        return new LlmPrompt(blankToNull(systemPrompt), promptMessages);
    }

    /**
     * system 消息合并到顶层 system，其余可识别角色按原顺序保留给 llm 模块继续处理。
     */
    private void appendPromptMessage(StringBuilder systemBuilder, List<LlmPromptMessage> promptMessages, ChatMessage message) {
        if (message == null) {
            return;
        }
        String content = extractMessageText(message);
        if (content == null || content.isBlank()) {
            return;
        }
        if (message.getRole() == ChatMessageRole.SYSTEM) {
            appendLine(systemBuilder, content);
            return;
        }
        LlmPromptRole promptRole = toPromptRole(message.getRole());
        if (promptRole != null) {
            promptMessages.add(new LlmPromptMessage(promptRole, content));
        }
    }

    /**
     * 优先读取标准 text part，其次兼容旧 content 的字符串/数组结构，保证真实流先跑通文本链路。
     */
    private String extractMessageText(ChatMessage message) {
        String partText = joinPartTexts(message == null ? null : message.getParts());
        if (partText != null) {
            return partText;
        }
        return extractTextValue(message == null ? null : message.getContent());
    }

    private String joinPartTexts(List<ChatMessagePart> parts) {
        if (parts == null || parts.isEmpty()) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (ChatMessagePart part : parts) {
            if (part != null && part.getText() != null && !part.getText().isBlank()) {
                appendLine(builder, part.getText());
            }
        }
        return blankToNull(builder.toString());
    }

    /**
     * 递归抽取 content 内的 text 字段，为后续富内容扩展保留单点演进位置。
     */
    private String extractTextValue(Object value) {
        if (value instanceof String text) {
            return blankToNull(text);
        }
        if (value instanceof List<?> list) {
            StringBuilder builder = new StringBuilder();
            for (Object item : list) {
                appendLine(builder, extractTextValue(item));
            }
            return blankToNull(builder.toString());
        }
        if (value instanceof Map<?, ?> map) {
            if (map.get("text") != null) {
                return extractTextValue(map.get("text"));
            }
            if (map.get("content") != null) {
                return extractTextValue(map.get("content"));
            }
        }
        return null;
    }

    private LlmPromptRole toPromptRole(ChatMessageRole role) {
        if (role == null) {
            return null;
        }
        return switch (role) {
            case USER -> LlmPromptRole.USER;
            case ASSISTANT -> LlmPromptRole.ASSISTANT;
            default -> null;
        };
    }

    private String resolveTraceId(ChatExecutionCommand command) {
        return command == null || command.getRequestContext() == null
                ? null
                : command.getRequestContext().getTraceId();
    }

    private void appendLine(StringBuilder builder, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append('\n');
        }
        builder.append(value);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    /**
     * 按约定条件接入 Context 模块，并把 progress/annotation/usage 收口为流前缀与后续 prompt 输入。
     */
    private ContextOutput prepareContext(
            ChatExecutionCommand command,
            String traceId,
            ChatPersistenceSession persistenceSession,
            ChatExecutionState executionState) {
        if (!shouldPrepareContext(command)) {
            return new ContextOutput(
                    command == null ? List.of() : safeMessages(command.getMessages()),
                    null,
                    List.of(),
                    null,
                    null);
        }

        ChatContextProgressSinkAdapter progressSinkAdapter = new ChatContextProgressSinkAdapter(traceId, chatProgressCoordinator);
        ContextPreparationResult result = contextPreparationApplicationService.prepare(
                buildContextPreparationCommand(command, persistenceSession, executionState),
                progressSinkAdapter);

        List<StreamEventDto> prefixEvents = new ArrayList<>(progressSinkAdapter.getEmittedEvents());
        appendAnnotationEvent(prefixEvents, traceId, result == null || result.getAnnotationSnapshot() == null
                ? null
                : result.getAnnotationSnapshot().getChatSummary());
        appendAnnotationEvent(prefixEvents, traceId, result == null || result.getAnnotationSnapshot() == null
                ? null
                : result.getAnnotationSnapshot().getCodeContextBuffer());

        LlmUsage accumulatedUsage = chatUsageAccumulator.accumulate(
                null,
                result == null || result.getUsage() == null ? null : result.getUsage().getTotalUsage());
        return new ContextOutput(
                toChatMessages(result == null ? null : result.getSanitizedMessages(), command == null ? null : command.getMessages()),
                result == null ? null : result.getContextBuffer(),
                prefixEvents,
                accumulatedUsage,
                result);
    }

    private boolean shouldPrepareContext(ChatExecutionCommand command) {
        return command != null
                && Boolean.TRUE.equals(command.getContextOptimization())
                && command.getWorkspaceFiles() != null
                && !command.getWorkspaceFiles().allFiles().isEmpty();
    }

    private Map<String, WorkspaceFileInputDto> toContextFiles(ChatExecutionCommand command) {
        if (command == null || command.getWorkspaceFiles() == null || command.getWorkspaceFiles().allFiles().isEmpty()) {
            return Map.of();
        }
        Map<String, WorkspaceFileInputDto> files = new LinkedHashMap<>();
        for (WorkspaceFile file : command.getWorkspaceFiles().allFiles()) {
            if (file == null || file.getPath() == null) {
                continue;
            }
            String type = file.getType() == WorkspaceFileType.FOLDER ? "folder" : "file";
            files.put(file.getPath().getRelativePath(), new WorkspaceFileInputDto(
                    type,
                    file.getContent(),
                    file.isBinary(),
                    file.getLocked(),
                    file.getLockedByFolder()));
        }
        return files;
    }

    private List<ContextMessage> toContextMessages(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return List.of();
        }
        List<ContextMessage> contextMessages = new ArrayList<>(messages.size());
        for (ChatMessage message : messages) {
            contextMessages.add(new ContextMessage(
                    message == null ? null : message.getId(),
                    ContextMessageRole.fromValue(message == null || message.getRole() == null ? null : message.getRole().name()),
                    message == null ? null : message.getContent(),
                    message == null ? List.of() : new ArrayList<>(message.getAnnotations())));
        }
        return contextMessages;
    }

    private List<ChatMessage> toChatMessages(List<ContextMessage> contextMessages, List<ChatMessage> fallbackMessages) {
        if (contextMessages == null || contextMessages.isEmpty()) {
            return safeMessages(fallbackMessages);
        }
        List<ChatMessage> chatMessages = new ArrayList<>(contextMessages.size());
        for (ContextMessage contextMessage : contextMessages) {
            chatMessages.add(new ChatMessage(
                    contextMessage == null ? null : contextMessage.getId(),
                    ChatMessageRole.fromValue(contextMessage == null || contextMessage.getRole() == null ? null : contextMessage.getRole().name()),
                    contextMessage == null ? null : contextMessage.getContent(),
                    List.of(),
                    contextMessage == null || contextMessage.getAnnotations() == null ? List.of() : new ArrayList<>(contextMessage.getAnnotations()),
                    List.of(),
                    Map.of()));
        }
        return chatMessages;
    }

    private List<ChatMessage> safeMessages(List<ChatMessage> messages) {
        return messages == null ? List.of() : messages;
    }

    private void appendAnnotationEvent(List<StreamEventDto> events, String traceId, com.bolt.workbench.backend.modules.context.domain.ChatContextSummary annotation) {
        if (annotation == null) {
            return;
        }
        events.add(chatStreamEventMapper.annotation(
                traceId,
                "chatSummary",
                details(
                        "summary", annotation.getSummary(),
                        "chatId", annotation.getChatId())));
    }

    private void appendAnnotationEvent(List<StreamEventDto> events, String traceId, com.bolt.workbench.backend.modules.context.domain.CodeContextBuffer annotation) {
        if (annotation == null) {
            return;
        }
        events.add(chatStreamEventMapper.annotation(
                traceId,
                "codeContext",
                Map.of("files", annotation.getFiles() == null ? List.of() : annotation.getFiles())));
    }

    private int safeUsageValue(Integer value) {
        return value == null ? 0 : value;
    }


    private void markContextPreparingIfNeeded(ChatExecutionCommand command, ChatExecutionState executionState, String traceId) {
        if (!shouldPrepareContext(command) || resolveRunId(executionState) == null) {
            return;
        }
        try {
            chatRunRecorder.markContextPreparing(executionState);
        } catch (Exception ex) {
            log.warn("Failed to mark context preparing, traceId={}, runId={}", traceId, resolveRunId(executionState), ex);
        }
    }

    private void markContextPreparedIfNeeded(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Long contextSnapshotId,
            String traceId) {
        if (!shouldPrepareContext(command) || resolveRunId(executionState) == null) {
            return;
        }
        try {
            chatRunRecorder.markContextPrepared(executionState, contextSnapshotId);
        } catch (Exception ex) {
            log.warn("Failed to mark context prepared, traceId={}, runId={}", traceId, resolveRunId(executionState), ex);
        }
    }

    /**
     * begin 阶段 session 保留 run 引用，绑定后回填到内存态用于后续 metadata 透出 snapshotId。
     */
    private void bindContextSnapshotToSession(ChatPersistenceSession session, Long contextSnapshotId) {
        if (session == null || session.getRun() == null || contextSnapshotId == null) {
            return;
        }
        session.getRun().setContextSnapshotId(contextSnapshotId);
    }

    private void markStreaming(ChatExecutionState executionState, String traceId) {
        if (resolveRunId(executionState) == null) {
            return;
        }
        try {
            chatRunRecorder.markStreaming(executionState);
        } catch (Exception ex) {
            log.warn("Failed to mark streaming, traceId={}, runId={}", traceId, resolveRunId(executionState), ex);
        }
    }

    /**
     * context 快照落库失败只记录日志，不允许破坏主流程；runId 缺失时显式按空 runId 降级。
     */
    private Long tryPersistContextSnapshot(
            ChatExecutionCommand command,
            ContextPreparationResult contextPreparationResult,
            ChatPersistenceSession persistenceSession,
            ChatExecutionState executionState,
            String traceId) {
        if (contextPreparationResult == null) {
            return null;
        }
        Long runId = executionState == null || executionState.getRunId() == null
                ? null
                : executionState.getRunId().asLong();
        if (runId == null) {
            log.warn("Persisting context snapshot without runId, traceId={}", traceId);
        }
        try {
            return contextSnapshotRecorder.record(
                    buildContextPreparationCommand(command, persistenceSession, executionState),
                    contextPreparationResult,
                    command == null ? null : command.getRequestContext(),
                    runId);
        } catch (Exception ex) {
            if (isStrictSnapshotRecordMode()) {
                throw ex;
            }
            log.warn("Failed to trigger context snapshot persistence, traceId={}, runId={}", traceId, runId, ex);
            return null;
        }
    }

    /**
     * strict 模式下快照失败可终止 run；best-effort 保持告警降级。
     */
    private boolean isStrictSnapshotRecordMode() {
        return contextProperties != null
                && contextProperties.getSnapshot() != null
                && contextProperties.getSnapshot().getRecordMode() == com.bolt.workbench.backend.modules.context.application.ContextProperties.RecordMode.STRICT;
    }

    /**
     * 真实流默认带上占位 finishReason，并把 context usage 作为后续 completion 聚合的基线。
     */
    private ChatExecutionState createExecutionState(LlmUsage initialUsage) {
        return ChatExecutionState.builder()
                .phase(RESPONSE_PHASE)
                .finishReason(new ChatFinishReason(FINISH_REASON_PLACEHOLDER))
                .segmentCount(0)
                .responseSegmentCount(0)
                .usage(initialUsage)
                .build();
    }

    /**
     * 显式记录 started 时刻，确保 started 后错误能稳定切到流内 error 路径。
     */
    private Flux<StreamEventDto> createResponseStartedEvent(String traceId, ChatExecutionState executionState) {
        return Flux.defer(() -> {
            markStreaming(executionState, traceId);
            executionState.markResponseStarted(RESPONSE_PHASE);
            return Flux.just(chatProgressCoordinator.createProgressEvent(
                    traceId,
                    RESPONSE_PHASE,
                    "in-progress",
                    5,
                    RESPONSE_IN_PROGRESS));
        });
    }

    /**
     * token 事件发出时顺带累计片段数，为续写或 watchdog 扩展保留最小状态。
     */
    private StreamEventDto mapTokenEvent(
            String traceId,
            String token,
            ChatExecutionState executionState,
            StringBuilder assistantResponse) {
        if (token != null) {
            assistantResponse.append(token);
            executionState.appendAssistantContent(token);
        }
        executionState.recordSegment();
        return chatStreamEventMapper.token(traceId, token);
    }

    /**
     * 命中 length 时按 orchestrator 决定是否续写；超过段数上限则转成受控错误结束流。
     */
    private Flux<StreamEventDto> continueIfNecessary(
            String traceId,
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            String assistantResponse,
            ChatProjectActionStreamEmitter projectActionEmitter) {
        ChatContinuationOrchestrator.ContinuationPlan continuationPlan = chatContinuationOrchestrator.planNextSegment(
                command,
                executionState,
                command == null ? null : command.getContinuationPolicy(),
                messages,
                assistantResponse);
        if (continuationPlan.maxSegmentsReached()) {
            return Flux.error(new BizException(
                    ErrorCodes.INVALID_REQUEST,
                    "Cannot continue message: Maximum segments reached"));
        }
        if (!continuationPlan.shouldContinue()) {
            return Flux.empty();
        }
        LlmCallApplicationService.PreparedExecution continuationExecution = prepareStreamingExecution(
                command,
                contextOutput,
                executionState,
                continuationPlan.nextMessages());
        // T05：续写复用同一个 ProjectAction 发射器，保证跨段去重 / sequence 连续。
        return streamResponseSegments(
                traceId,
                command,
                contextOutput,
                executionState,
                continuationPlan.nextMessages(),
                continuationExecution,
                projectActionEmitter);
    }

    /**
     * 正常完成时统一补 usage annotation、response complete 和 done，保证 fake/real 终态一致。
     */
    private List<StreamEventDto> buildSuccessTailEvents(String traceId, ChatExecutionCommand command, ChatExecutionState executionState) {
        ChatPersistenceSession completionSession = completePersistence(command, executionState);
        LlmUsage usage = executionState.getUsage();
        int promptTokens = safeUsageValue(usage == null ? null : usage.getInputTokens());
        int completionTokens = safeUsageValue(usage == null ? null : usage.getOutputTokens());
        int totalTokens = safeUsageValue(usage == null ? null : usage.getTotalTokens());
        return List.of(
                buildCompletionMetadataEvent(traceId, completionSession, executionState),
                chatStreamEventMapper.usage(traceId, promptTokens, completionTokens, totalTokens),
                chatProgressCoordinator.createProgressEvent(
                        traceId,
                        RESPONSE_PHASE,
                        "complete",
                        6,
                        RESPONSE_COMPLETE),
                chatStreamEventMapper.done(
                        traceId,
                        normalizeFinishReason(executionState.getFinishReason() == null
                                ? null
                                : executionState.getFinishReason().getValue()),
                        promptTokens,
                        completionTokens,
                        totalTokens));
    }

    /**
     * preflight 异常继续外抛；started 后异常改写成单个 error 事件并关闭流。
     */
    private Flux<StreamEventDto> handleStreamingError(
            String traceId,
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            ChatProjectActionStreamEmitter projectActionEmitter,
            Throwable error) {
        if (executionState == null || !executionState.isResponseStarted() || !executionState.markErrorEmitted()) {
            return Flux.error(error);
        }
        ChatPersistenceSession terminalSession = persistAbnormalTerminal(command, executionState, error);
        // T05：失败/取消/timeout 不得出现悬挂 ProjectAction open，在终态 metadata + error 事件之前补发 close。
        java.util.List<StreamEventDto> events = new java.util.ArrayList<>();
        if (projectActionEmitter != null) {
            events.addAll(projectActionEmitter.closeOpenArtifacts());
        }
        events.add(buildTerminalMetadataEvent(traceId, terminalSession, executionState, error));
        events.add(chatExceptionMapper.toErrorEvent(traceId, error));
        return Flux.fromIterable(events);
    }

    /**
     * preflight 失败仍需降级成兼容流内错误事件，避免 resolver 异常泄露为底层 transport 500。
     */
    private Flux<StreamEventDto> emitPreflightError(
            String traceId,
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Throwable error) {
        ChatPersistenceSession terminalSession = persistAbnormalTerminal(command, executionState, error);
        List<StreamEventDto> events = new ArrayList<>();
        Map<String, Object> metadata = buildChatRunMetadata(terminalSession, executionState);
        putIfPresent(metadata, "terminalStatus", resolveTerminalStatus(error));
        if (!metadata.isEmpty()) {
            events.add(chatStreamEventMapper.chatRunMetadata(traceId, metadata));
        }
        events.add(chatExceptionMapper.toErrorEvent(traceId, error));
        return Flux.fromIterable(events);
    }

    /**
     * 成功尾部先完成事务，再生成 complete/done 事件，避免数据库失败时伪造已完成状态。
     */
    private ChatPersistenceSession completePersistence(ChatExecutionCommand command, ChatExecutionState executionState) {
        return chatPersistenceOrchestrator.complete(
                command,
                executionState,
                executionState == null ? null : executionState.getAssistantContent());
    }

    /**
     * started 后异常必须进入 PostgreSQL 终态；落库失败只记录日志，避免吞掉流内 error 事件。
     */
    private ChatPersistenceSession persistAbnormalTerminal(ChatExecutionCommand command, ChatExecutionState executionState, Throwable error) {
        try {
            if (error instanceof ChatRunCancelledException) {
                return chatPersistenceOrchestrator.cancel(command, executionState, executionState == null ? null : executionState.getAssistantContent());
            }
            if (isTimeout(error)) {
                return chatPersistenceOrchestrator.timeout(command, executionState, error, executionState == null ? null : executionState.getAssistantContent());
            }
            return chatPersistenceOrchestrator.fail(command, executionState, error, executionState == null ? null : executionState.getAssistantContent());
        } catch (Exception ex) {
            log.warn(
                    "Failed to persist abnormal terminal state, runId={}",
                    executionState == null || executionState.getRunId() == null ? null : executionState.getRunId().getValue(),
                    ex);
            return ChatPersistenceSession.builder().build();
        }
    }

    private List<StreamEventDto> buildBeginMetadataEvents(
            String traceId,
            ChatPersistenceSession session,
            ChatExecutionState executionState) {
        Map<String, Object> metadata = buildChatRunMetadata(session, executionState);
        return metadata.isEmpty() ? List.of() : List.of(chatStreamEventMapper.chatRunMetadata(traceId, metadata));
    }

    private StreamEventDto buildCompletionMetadataEvent(
            String traceId,
            ChatPersistenceSession session,
            ChatExecutionState executionState) {
        Map<String, Object> metadata = new LinkedHashMap<>(buildChatRunMetadata(session, executionState));
        putIfPresent(metadata, "finishReason", normalizeFinishReason(executionState == null || executionState.getFinishReason() == null
                ? null
                : executionState.getFinishReason().getValue()));
        return chatStreamEventMapper.chatRunMetadata(traceId, metadata);
    }

    private StreamEventDto buildTerminalMetadataEvent(
            String traceId,
            ChatPersistenceSession session,
            ChatExecutionState executionState,
            Throwable error) {
        Map<String, Object> metadata = new LinkedHashMap<>(buildChatRunMetadata(session, executionState));
        putIfPresent(metadata, "terminalStatus", resolveTerminalStatus(error));
        return chatStreamEventMapper.chatRunMetadata(traceId, metadata);
    }

    /**
     * chatRun metadata 只写安全运行态摘要，严禁把 runtime credential 或 secretHint 暴露到 stream。
     */
    private Map<String, Object> buildChatRunMetadata(ChatPersistenceSession session, ChatExecutionState executionState) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        if (session == null) {
            appendRuntimeMetadata(metadata, executionState);
            return metadata;
        }
        putIfPresent(metadata, "conversationId", session.getConversation() == null ? null : session.getConversation().getId());
        putIfPresent(metadata, "runId", session.getRun() == null ? null : session.getRun().getId());
        putIfPresent(metadata, "requestMessageId", session.getUserMessage() == null ? null : session.getUserMessage().getId());
        putIfPresent(metadata, "assistantMessageId", resolveAssistantMessageId(session));
        putIfPresent(metadata, "contextSnapshotId", session.getRun() == null ? null : session.getRun().getContextSnapshotId());
        appendRuntimeMetadata(metadata, executionState);
        return metadata;
    }

    private Long resolveAssistantMessageId(ChatPersistenceSession session) {
        if (session == null) {
            return null;
        }
        if (session.getAssistantMessage() != null && session.getAssistantMessage().getId() != null) {
            return session.getAssistantMessage().getId();
        }
        return session.getRun() == null ? null : session.getRun().getAssistantMessageId();
    }

    private String resolveTerminalStatus(Throwable error) {
        if (error instanceof ChatRunCancelledException) {
            return ChatRunStatus.CANCELLED.name();
        }
        if (isTimeout(error)) {
            return ChatRunStatus.TIMEOUT.name();
        }
        return ChatRunStatus.FAILED.name();
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, String.valueOf(value));
        }
    }

    /**
     * runtime metadata 只记录 provider/model/profileId/source/legacyUsed，供旧前端忽略、新链路审计。
     */
    private void appendRuntimeMetadata(Map<String, Object> metadata, ChatExecutionState executionState) {
        if (executionState == null) {
            return;
        }
        putIfPresent(metadata, "provider", executionState.getRuntimeProvider());
        putIfPresent(metadata, "model", executionState.getRuntimeModel());
        putIfPresent(metadata, "profileId", executionState.getRuntimeProfileId());
        CredentialSource credentialSource = executionState.getRuntimeCredentialSource();
        putIfPresent(metadata, "credentialSource", credentialSource == null ? null : credentialSource.name());
        putIfPresent(metadata, "legacyUsed", executionState.getRuntimeLegacyUsed());
    }

    /**
     * 从 PreparedExecution 提取可公开的 runtime 摘要，确保 chat 不接触明文 credential。
     */
    private void applyRuntimeMetadata(
            ChatExecutionState executionState,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (executionState == null || preparedExecution == null || preparedExecution.getBridge() == null) {
            return;
        }
        ProviderRuntimeProfile runtimeProfile = preparedExecution.getBridge().getRuntimeProfile();
        ProviderResolutionTrace resolutionTrace = runtimeProfile == null ? null : runtimeProfile.getResolutionTrace();
        executionState.recordRuntimeResolution(
                runtimeProfile == null ? null : runtimeProfile.getProvider(),
                runtimeProfile == null ? null : runtimeProfile.getModel(),
                runtimeProfile == null || runtimeProfile.getProfileId() == null
                        ? null
                        : runtimeProfile.getProfileId().getValue(),
                resolutionTrace == null ? null : resolutionTrace.getCredentialSource(),
                resolutionTrace == null ? null : resolutionTrace.isLegacyUsed());
    }

    private boolean isTimeout(Throwable error) {
        String message = error == null ? null : error.getMessage();
        return message != null && message.toLowerCase(java.util.Locale.ROOT).contains("timeout");
    }

    private String normalizeFinishReason(String finishReason) {
        return finishReason == null || finishReason.isBlank() ? FINISH_REASON_PLACEHOLDER : finishReason;
    }

    private static class ChatRunCancelledException extends RuntimeException {
        private ChatRunCancelledException() {
            super("Chat run cancelled");
        }
    }

    /**
     * 组装 Context command 时补齐 run/conversation/request/trace/runtimeOptions，保证前端零改动。
     */
    private ContextPreparationCommand buildContextPreparationCommand(
            ChatExecutionCommand command,
            ChatPersistenceSession persistenceSession,
            ChatExecutionState executionState) {
        Long runId = executionState == null || executionState.getRunId() == null
                ? null
                : executionState.getRunId().asLong();
        Long conversationId = persistenceSession == null || persistenceSession.getConversation() == null
                ? null
                : persistenceSession.getConversation().getId();
        Long requestMessageId = persistenceSession == null || persistenceSession.getUserMessage() == null
                ? null
                : persistenceSession.getUserMessage().getId();
        return ContextPreparationCommand.builder()
                .runId(runId == null ? null : ChatRunId.fromLong(runId))
                .conversationId(conversationId == null ? null : ChatConversationId.fromLong(conversationId))
                .requestMessageId(requestMessageId == null ? null : ChatMessageId.fromLong(requestMessageId))
                .traceContext(resolveTraceId(command))
                .requestContext(command == null ? null : command.getRequestContext())
                .messages(toContextMessages(command == null ? null : command.getMessages()))
                .files(toContextFiles(command))
                .modelSelection(command == null ? null : command.getModelSelection())
                .providerName(command == null ? null : command.getProviderName())
                .providerConfig(command == null ? null : command.getProviderConfig())
                .chatMode(ChatMode.resolveValue(command == null ? null : command.getChatMode()))
                .promptId(command == null ? null : command.getPromptId())
                .contextOptimization(command == null ? null : command.getContextOptimization())
                .requestBodyApiKeys(command == null ? null : command.getRequestBodyApiKeys())
                .options(LlmExecutionOptions.builder().streamOutput(false).build())
                .runtimeOptions(toContextRuntimeOptions(command))
                .build();
    }

    /**
     * 运行时可调选项按最小字段透传给 Context，避免重复解析原始请求体。
     */
    private Map<String, Object> toContextRuntimeOptions(ChatExecutionCommand command) {
        Map<String, Object> options = new LinkedHashMap<>();
        if (command != null) {
            putIfPresent(options, "maxLlmSteps", command.getMaxLlmSteps());
            putIfPresent(options, "maxResponseSegments", command.getMaxResponseSegments());
            putIfPresent(options, "enableContinuation", command.getEnableContinuation());
            putIfPresent(options, "enableToolCalls", command.getEnableToolCalls());
        }
        return options;
    }

    private record ContextOutput(
            List<ChatMessage> messages,
            String contextBuffer,
            List<StreamEventDto> prefixEvents,
            LlmUsage accumulatedUsage,
            ContextPreparationResult contextPreparationResult,
            Long contextSnapshotId) {

        private ContextOutput(
                List<ChatMessage> messages,
                String contextBuffer,
                List<StreamEventDto> prefixEvents,
                LlmUsage accumulatedUsage,
                ContextPreparationResult contextPreparationResult) {
            this(messages, contextBuffer, prefixEvents, accumulatedUsage, contextPreparationResult, null);
        }

        private ContextOutput withContextSnapshotId(Long contextSnapshotId) {
            return new ContextOutput(messages, contextBuffer, prefixEvents, accumulatedUsage, contextPreparationResult, contextSnapshotId);
        }
    }
}
