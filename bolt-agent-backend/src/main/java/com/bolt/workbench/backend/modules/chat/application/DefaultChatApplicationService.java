package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceSession;
import com.bolt.workbench.backend.modules.chat.application.prompt.ChatMainPromptAdapter;
import com.bolt.workbench.backend.modules.chat.application.react.observation.AgentObservationIngestService;
import com.bolt.workbench.backend.modules.chat.application.react.observation.AgentObservationSubmitCommand;
import com.bolt.workbench.backend.modules.chat.application.react.orchestration.ChatReactExecutionContext;
import com.bolt.workbench.backend.modules.chat.application.react.orchestration.ChatReactOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSessionRegistry;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolGate;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolSelection;
import com.bolt.workbench.backend.modules.chat.application.tool.NativeProjectActionEmissionResult;
import com.bolt.workbench.backend.modules.chat.application.tool.NativeProjectActionEmitter;
import com.bolt.workbench.backend.modules.chat.application.tool.ProjectActionNativeModeResolver;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolSpecificationMapper;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatRunRecorder;
import com.bolt.workbench.backend.modules.chat.application.progress.ChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionV2Emitter;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.usage.ChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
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
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.NativeToolCallEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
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
import java.util.function.Consumer;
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
    private final ChatStreamV2Mapper chatStreamV2Mapper = new ChatStreamV2Mapper();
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
    private ChatReactOrchestrator chatReactOrchestrator;
    private AgentRunSessionRegistry agentRunSessionRegistry;
    private AgentObservationIngestService agentObservationIngestService;
    private final boolean fakeStreamEnabled;
    private final Duration cancellationPollInterval;
    /** native tool calls 到 ProjectAction SSE 的主链路发射器；未注入时仅保留 token/usage 兼容路径。 */
    private NativeProjectActionEmitter nativeProjectActionEmitter;
    /** typed SSE v2 ProjectAction 增量发射器；未注入时只保留 tool.call 状态事件。 */
    private ProjectActionV2Emitter projectActionV2Emitter;
    /**
     * T07 第二阶段：native tool calling 灰度闸门。
     * setter 注入，未注入或 flag 关闭时仅关闭 native tools，不再自动回退文本项目动作协议。
     */
    private ChatNativeToolGate chatNativeToolGate;
    /** native-only 模式解析器：按 feature/capability 决定是否下发项目工具。 */
    private ProjectActionNativeModeResolver projectActionNativeModeResolver;

    /**
     * T07 第三阶段子阶段 B：将 native tool 描述符映射为 LangChain4j ToolSpecification 的适配器。
     * setter 注入，未注入时主链路降级为仅保留判决日志，不写回 toolSpecifications。
     */
    private ProjectActionToolSpecificationMapper projectActionToolSpecificationMapper;

    /**
     * 保留 15 参重载供现有测试与旧装配入口使用；真实主链路统一走 native tool calls。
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
                (ObjectProvider<ChatMainPromptAdapter>) null);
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
            ObjectProvider<ChatMainPromptAdapter> chatMainPromptAdapterProvider) {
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
    }

    /**
     * 注入 ReAct 主编排器；未注入时 v2 主链路保守回退到现有单段流逻辑，避免测试装配直接崩溃。
     */
    @Autowired(required = false)
    public void setChatReactOrchestrator(ChatReactOrchestrator chatReactOrchestrator) {
        this.chatReactOrchestrator = chatReactOrchestrator;
    }

    /**
     * 注入 run session registry，供 observation 回传与 step 等待点在同一进程内对接。
     */
    @Autowired(required = false)
    public void setAgentRunSessionRegistry(AgentRunSessionRegistry agentRunSessionRegistry) {
        this.agentRunSessionRegistry = agentRunSessionRegistry;
    }

    /**
     * 注入 observation ingest service；控制器 submitObservation 会通过它进入 ReAct 子层。
     */
    @Autowired(required = false)
    public void setAgentObservationIngestService(AgentObservationIngestService agentObservationIngestService) {
        this.agentObservationIngestService = agentObservationIngestService;
    }

    /**
     * T07 第二阶段：setter 注入 native tool calling 灰度闸门，避免改动现有 3 个构造器签名。
     * 未注入时 selectNativeTools 强制返回 disabled，只保留普通 token/usage 兼容路径。
     */
    @Autowired(required = false)
    public void setChatNativeToolGate(ChatNativeToolGate chatNativeToolGate) {
        this.chatNativeToolGate = chatNativeToolGate;
    }

    /**
     * 注入 native mode resolver；存在时优先使用它，统一由能力与开关决定项目工具可用性。
     */
    @Autowired(required = false)
    public void setProjectActionNativeModeResolver(ProjectActionNativeModeResolver projectActionNativeModeResolver) {
        this.projectActionNativeModeResolver = projectActionNativeModeResolver;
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
     * 注入 native ProjectAction emitter；测试未注入时主链路不会回退到文本项目动作协议。
     */
    @Autowired(required = false)
    public void setNativeProjectActionEmitter(NativeProjectActionEmitter nativeProjectActionEmitter) {
        this.nativeProjectActionEmitter = nativeProjectActionEmitter;
    }

    /**
     * 注入 ProjectAction v2 增量发射器，供 streamV2 从 tool arguments delta 生成 project.action.*。
     */
    @Autowired(required = false)
    public void setProjectActionV2Emitter(ProjectActionV2Emitter projectActionV2Emitter) {
        this.projectActionV2Emitter = projectActionV2Emitter;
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
     * T05 typed SSE v2 入口：复用 persistence/context/preflight，只把输出协议切换为 ChatStreamEvent。
     */
    @Override
    public Flux<ChatStreamEvent> streamV2(ChatExecutionCommand command) {
        return Mono.fromCallable(() -> chatPersistenceOrchestrator.begin(command))
                .doOnError(error -> log.warn("Chat v2 persistence begin failed before stream events: {}", error.toString(), error))
                .defaultIfEmpty(ChatPersistenceSession.builder().build())
                .subscribeOn(Schedulers.boundedElastic())
                .flatMapMany(session -> createRealStreamV2(command, session));
    }

    /**
     * observation POST 入口只委托 react ingest service，保证幂等和步进逻辑不回流到 controller。
     */
    @Override
    public AgentObservationAcceptResult submitObservation(AgentObservationSubmitCommand command) {
        if (agentObservationIngestService == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "ReAct observation ingest service is not configured");
        }
        return agentObservationIngestService.ingest(command);
    }

    /**
     * v2 主链路在首个 run.started 前完成 context 与 runtime preflight，避免 started 后泄露 resolver 异常。
     */
    private Flux<ChatStreamEvent> createRealStreamV2(ChatExecutionCommand command, ChatPersistenceSession persistenceSession) {
        String traceId = resolveTraceId(command);
        ChatExecutionState executionState = createExecutionState(null);
        if (persistenceSession != null && persistenceSession.getRun() != null) {
            executionState.setRunId(ChatRunId.fromLong(persistenceSession.getRun().getId()));
        }
        try {
            markContextPreparingIfNeeded(command, executionState, traceId);
            ContextOutput contextOutput = prepareContext(command, traceId, persistenceSession, executionState);
            executionState.recordCompletion(
                    executionState.getFinishReason(),
                    chatUsageAccumulator.accumulate(executionState.getUsage(), contextOutput.accumulatedUsage()));
            Long contextSnapshotId = tryPersistContextSnapshot(command, contextOutput.contextPreparationResult(), persistenceSession, executionState, traceId);
            bindContextSnapshotToSession(persistenceSession, contextSnapshotId);
            markContextPreparedIfNeeded(command, executionState, contextSnapshotId, traceId);
            LlmCallApplicationService.PreparedExecution preparedExecution = prepareStreamingExecution(
                    command,
                    contextOutput.withContextSnapshotId(contextSnapshotId),
                    executionState,
                    contextOutput.messages());
            Flux<ChatStreamEvent> stream = Flux.concat(
                            createRunStartedEventV2(traceId, command, persistenceSession, executionState),
                            streamReactSegmentsV2(
                                    traceId,
                                    command,
                                    contextOutput.withContextSnapshotId(contextSnapshotId),
                                    persistenceSession,
                                    executionState,
                                    contextOutput.messages(),
                                    preparedExecution),
                            Flux.defer(() -> Flux.fromIterable(buildSuccessTailEventsV2(traceId, command, executionState))))
                    .onErrorResume(error -> handleStreamingErrorV2(command, executionState, error));
            return withRunLockV2(executionState, stream);
        } catch (Throwable error) {
            return handleStreamingErrorV2(command, executionState, error);
        }
    }

    /**
     * build/native typed SSE v2 主路径统一切到 react 子层，保留同一 run 的 SSE 和 observation 续步。
     */
    private Flux<ChatStreamEvent> streamReactSegmentsV2(
            String traceId,
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatPersistenceSession persistenceSession,
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (chatReactOrchestrator == null || agentRunSessionRegistry == null) {
            return streamResponseSegmentsV2(
                    traceId,
                    command,
                    contextOutput,
                    executionState,
                    messages,
                    preparedExecution);
        }
        String runId = resolveRunId(executionState);
        int maxSteps = command != null && command.getMaxLlmSteps() != null && command.getMaxLlmSteps() > 0
                ? command.getMaxLlmSteps()
                : 1;
        AgentRunSession session = agentRunSessionRegistry.create(runId == null ? traceId : runId, maxSteps);
        ProjectActionV2Emitter.Session projectActionSession = projectActionV2Emitter == null
                ? null
                : projectActionV2Emitter.openSession(traceId, resolveRunId(executionState));
        ChatReactExecutionContext reactExecutionContext = ChatReactExecutionContext.builder()
                .traceId(traceId)
                .command(command)
                .executionState(executionState)
                .runSession(session)
                .initialMessages(messages)
                .observationTimeout(Duration.ofMinutes(5))
                .preparedExecutionFactory(nextMessages -> prepareStreamingExecution(command, contextOutput, executionState, nextMessages))
                .llmStreamFactory(llmCallApplicationService::streamPreparedEvents)
                .continuationPlanner(nextMessages -> chatContinuationOrchestrator.planNextSegment(
                        command,
                        executionState,
                        command == null ? null : command.getContinuationPolicy(),
                        nextMessages,
                        executionState.getAssistantContent()))
                .supplementalEventMapper(event -> mapReactSupplementalEventsV2(projectActionSession, executionState, event))
                .autoObservationFailureExtractor(event -> extractReactAutoObservationFailure(projectActionSession, event))
                .stopReasonRecorder(executionState::setReactStopReason)
                .cancellationSignalSupplier(() -> createCancellationPollingSignal(executionState))
                .build();
        return chatReactOrchestrator.orchestrate(reactExecutionContext)
                .doFinally(signalType -> agentRunSessionRegistry.remove(runId == null ? traceId : runId));
    }

    /**
     * react 主循环内仍复用既有 project.action 安全边界，避免新子层复制工具协议逻辑。
     */
    private List<ChatStreamEvent> mapReactSupplementalEventsV2(
            ProjectActionV2Emitter.Session projectActionSession,
            ChatExecutionState executionState,
            LlmStreamEvent event) {
        if (event == null || event.getType() == null) {
            return List.of();
        }
        if (event.getType() == LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA) {
            List<ChatStreamEvent> projectActionEvents = emitProjectActionDeltaEventsV2(projectActionSession, event);
            recordNativeProjectActionSummary(executionState, projectActionEvents);
            return projectActionEvents;
        }
        if (event.getType() == LlmStreamEvent.Type.TOOL_CALL_COMPLETED) {
            List<ChatStreamEvent> projectActionEvents = emitProjectActionCompletedV2(projectActionSession, event);
            recordNativeProjectActionSummary(executionState, projectActionEvents);
            return projectActionEvents;
        }
        return List.of();
    }

    /**
     * 仅在 tool call 完成后读取一次最近失败，避免 arguments delta 阶段的局部不完整 JSON被误判成最终失败。
     */
    private ToolCallFailureResult extractReactAutoObservationFailure(
            ProjectActionV2Emitter.Session projectActionSession,
            LlmStreamEvent event) {
        if (projectActionSession == null
                || event == null
                || event.getType() != LlmStreamEvent.Type.TOOL_CALL_COMPLETED) {
            return null;
        }
        return projectActionSession.takeLastFailure().orElse(null);
    }

    /**
     * 将内部 LlmStreamEvent 转成前端可见 typed SSE，默认丢弃 reasoning delta。
     */
    private Flux<ChatStreamEvent> streamResponseSegmentsV2(
            String traceId,
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        ProjectActionV2Emitter.Session projectActionSession = projectActionV2Emitter == null
                ? null
                : projectActionV2Emitter.openSession(traceId, resolveRunId(executionState));
        return streamResponseSegmentsV2(
                traceId,
                command,
                contextOutput,
                executionState,
                messages,
                preparedExecution,
                projectActionSession);
    }

    /**
     * repair/continuation 递归段复用同一 project.action session，保证 sequence 与 artifact 状态不重置。
     */
    private Flux<ChatStreamEvent> streamResponseSegmentsV2(
            String traceId,
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            LlmCallApplicationService.PreparedExecution preparedExecution,
            ProjectActionV2Emitter.Session projectActionSession) {
        Flux<Long> cancellationSignal = createCancellationPollingSignal(executionState);
        String messageId = resolveAssistantMessageId(executionState, traceId);
        StringBuilder assistantResponse = new StringBuilder();
        return llmCallApplicationService.streamPreparedEvents(preparedExecution)
                .concatMap(event -> mapLlmStreamEventV2(
                        messageId,
                        executionState,
                        assistantResponse,
                        projectActionSession,
                        event))
                .takeUntilOther(cancellationSignal)
                .concatWith(Flux.defer(() -> continueIfNecessaryV2(
                        traceId,
                        command,
                        contextOutput,
                        executionState,
                        messages,
                        assistantResponse.toString(),
                        projectActionSession)));
    }

    /**
     * run.started 只携带 C-Run 允许字段，并在事件发出前标记 run 进入 streaming。
     */
    private Flux<ChatStreamEvent> createRunStartedEventV2(
            String traceId,
            ChatExecutionCommand command,
            ChatPersistenceSession persistenceSession,
            ChatExecutionState executionState) {
        return Flux.defer(() -> {
            markStreaming(executionState, traceId);
            executionState.markResponseStarted(RESPONSE_PHASE);
            Map<String, Object> data = new LinkedHashMap<>(buildChatRunMetadata(persistenceSession, executionState));
            putRawIfPresent(data, "traceId", traceId);
            return Flux.just(chatStreamV2Mapper.runStarted(data));
        });
    }

    /**
     * v2 中只把 TEXT_DELTA 映射为 message.delta，reasoning 默认丢弃，tool arguments delta 只进入后端处理。
     */
    private Flux<ChatStreamEvent> mapLlmStreamEventV2(
            String messageId,
            ChatExecutionState executionState,
            StringBuilder assistantResponse,
            ProjectActionV2Emitter.Session projectActionSession,
            LlmStreamEvent event) {
        if (event == null || event.getType() == null) {
            return Flux.empty();
        }
        return switch (event.getType()) {
            case TEXT_DELTA -> Flux.just(mapTextDeltaV2(messageId, executionState, assistantResponse, event.getDelta()));
            case REASONING_DELTA, USAGE -> Flux.empty();
            case TOOL_CALL_STARTED -> Flux.just(chatStreamV2Mapper.toolCallStarted(event.getToolCallId(), event.getToolName()));
            case TOOL_CALL_ARGUMENTS_DELTA -> {
                // arguments delta 高频且无前端展示价值，只保留 project.action 后端主链路。
                List<ChatStreamEvent> projectActionEvents = emitProjectActionDeltaEventsV2(projectActionSession, event);
                recordNativeProjectActionSummary(executionState, projectActionEvents);
                yield Flux.fromIterable(projectActionEvents);
            }
            case TOOL_CALL_COMPLETED -> {
                executionState.recordNativeToolCalls(1);
                List<ChatStreamEvent> projectActionEvents = emitProjectActionCompletedV2(projectActionSession, event);
                recordNativeProjectActionSummary(executionState, projectActionEvents);
                yield Flux.concat(
                        Flux.fromIterable(projectActionEvents),
                        Flux.just(chatStreamV2Mapper.toolCallCompleted(event.getToolCallId(), event.getToolName())));
            }
            case FINISH -> {
                executionState.recordResponseSegment();
                executionState.recordCompletion(new ChatFinishReason(normalizeFinishReason(event.getFinishReason())), executionState.getUsage());
                yield Flux.empty();
            }
            case ERROR -> Flux.error(new BizException(
                    firstNonBlank(event.getErrorCode(), ErrorCodes.INTERNAL_ERROR),
                    firstNonBlank(event.getErrorMessage(), "Provider stream failed")));
        };
    }

    /**
     * 将 arguments delta 交给 ProjectAction v2 session；未配置时不向 v2 前端输出高频 tool.call.delta。
     */
    /**
     * 以 List 形式返回 delta 触发的 project.action 事件，便于同一分支同步回填运行态摘要。
     */
    private List<ChatStreamEvent> emitProjectActionDeltaEventsV2(
            ProjectActionV2Emitter.Session projectActionSession,
            LlmStreamEvent event) {
        if (projectActionSession == null) {
            return List.of();
        }
        return projectActionSession.onArgumentsDelta(event);
    }

    /**
     * tool call 完成时补齐 file.closed / command.requested，确保最终 byteLength 与 sha256 来自完整内容。
     */
    private List<ChatStreamEvent> emitProjectActionCompletedV2(
            ProjectActionV2Emitter.Session projectActionSession,
            LlmStreamEvent event) {
        if (projectActionSession == null) {
            return List.of();
        }
        return projectActionSession.onToolCallCompleted(event);
    }

    private ChatStreamEvent mapTextDeltaV2(
            String messageId,
            ChatExecutionState executionState,
            StringBuilder assistantResponse,
            String delta) {
        if (delta != null) {
            executionState.appendAssistantContent(delta);
            assistantResponse.append(delta);
        }
        executionState.recordSegment();
        return chatStreamV2Mapper.messageDelta(messageId, delta);
    }

    /**
     * tool_calls 收束后直接切回 observation / continuation 主语义，不再经过旧完成门禁。
     */
    private Flux<ChatStreamEvent> continueIfNecessaryV2(
            String traceId,
            ChatExecutionCommand command,
            ContextOutput contextOutput,
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            String assistantResponse,
            ProjectActionV2Emitter.Session projectActionSession) {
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
        return streamResponseSegmentsV2(
                traceId,
                command,
                contextOutput,
                executionState,
                continuationPlan.nextMessages(),
                continuationExecution,
                projectActionSession);
    }

    /**
     * v2 project.action 事件只回填安全摘要，供运行态统计与调试元数据复用。
     */
    private void recordNativeProjectActionSummary(
            ChatExecutionState executionState,
            List<ChatStreamEvent> projectActionEvents) {
        if (executionState == null || projectActionEvents == null || projectActionEvents.isEmpty()) {
            return;
        }
        for (ChatStreamEvent projectActionEvent : projectActionEvents) {
            if (projectActionEvent == null || projectActionEvent.getType() == null || projectActionEvent.getData() == null) {
                continue;
            }
            switch (projectActionEvent.getType()) {
                case PROJECT_ACTION_FILE_CLOSED -> {
                    Object path = projectActionEvent.getData().get("path");
                    executionState.recordNativeWrittenFile(path == null ? null : String.valueOf(path));
                }
                case PROJECT_ACTION_COMMAND_REQUESTED -> {
                    Object command = projectActionEvent.getData().get("command");
                    executionState.recordNativeCommandAction(command == null ? null : String.valueOf(command));
                }
                default -> {
                    // 其他 project.action 事件当前不影响运行态摘要统计。
                }
            }
        }
    }

    /**
     * v2 成功尾部先完成持久化，再输出 message.completed 与 run.completed。
     */
    private List<ChatStreamEvent> buildSuccessTailEventsV2(
            String traceId,
            ChatExecutionCommand command,
            ChatExecutionState executionState) {
        ChatPersistenceSession completionSession = completePersistence(command, executionState);
        String finishReason = normalizeFinishReason(executionState.getFinishReason() == null
                ? null
                : executionState.getFinishReason().getValue());
        Map<String, Object> runData = new LinkedHashMap<>(buildChatRunMetadata(completionSession, executionState));
        putRawIfPresent(runData, "traceId", traceId);
        putRawIfPresent(runData, "finishReason", finishReason);
        putRawIfPresent(runData, "usage", usageData(executionState.getUsage()));
        String messageId = completionSession != null && completionSession.getAssistantMessage() != null
                ? String.valueOf(completionSession.getAssistantMessage().getId())
                : resolveAssistantMessageId(executionState, traceId);
        return List.of(
                chatStreamV2Mapper.messageCompleted(messageId, safeContentLength(executionState.getAssistantContent()), finishReason),
                chatStreamV2Mapper.runCompleted(runData));
    }

    /**
     * v2 错误只输出 run.failed 摘要，复用 ChatExceptionMapper 做脱敏与错误码归一化。
     */
    private Flux<ChatStreamEvent> handleStreamingErrorV2(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Throwable error) {
        ChatPersistenceSession terminalSession = persistAbnormalTerminal(command, executionState, error);
        String runId = terminalSession == null || terminalSession.getRun() == null
                ? resolveRunId(executionState)
                : String.valueOf(terminalSession.getRun().getId());
        return Flux.just(chatStreamV2Mapper.runFailed(
                runId,
                chatExceptionMapper.resolveCode(error),
                chatExceptionMapper.resolveMessage(error),
                false));
    }

    private Flux<ChatStreamEvent> withRunLockV2(ChatExecutionState executionState, Flux<ChatStreamEvent> stream) {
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

    private String resolveAssistantMessageId(ChatExecutionState executionState, String traceId) {
        String runId = resolveRunId(executionState);
        return runId == null ? traceId : "assistant-" + runId;
    }

    private Map<String, Object> usageData(LlmUsage usage) {
        if (usage == null) {
            return null;
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("promptTokens", safeUsageValue(usage.getInputTokens()));
        data.put("completionTokens", safeUsageValue(usage.getOutputTokens()));
        data.put("totalTokens", safeUsageValue(usage.getTotalTokens()));
        return data;
    }

    private int safeContentLength(String content) {
        return content == null ? 0 : content.length();
    }

    private void putRawIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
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
                                preparedExecution),
                        Flux.defer(() -> Flux.fromIterable(buildSuccessTailEvents(traceId, command, executionState))))
                .onErrorResume(error -> handleStreamingError(traceId, command, executionState, error));
        return withRunLock(executionState, stream);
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
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        Flux<Long> cancellationSignal = createCancellationPollingSignal(executionState);
        StringBuilder assistantResponse = new StringBuilder();
        List<NativeToolCallEvent> nativeToolCalls = new ArrayList<>();
        Consumer<LlmTextResult> completionConsumer = result -> recordSegmentCompletion(executionState, result);
        Flux<String> tokenFlux = isNativeToolModeEnabled(executionState)
                ? llmCallApplicationService.streamPreparedExecution(preparedExecution, completionConsumer, nativeToolCalls::add)
                : llmCallApplicationService.streamPreparedExecution(preparedExecution, completionConsumer);
        return tokenFlux
                .map(token -> mapTokenEvent(traceId, token, executionState, assistantResponse))
                .takeUntilOther(cancellationSignal)
                // T06：本段完成后只消费 native tool calls，不再解析 assistant 文本中的 XML-like 项目动作协议。
                .concatWith(Flux.defer(() -> emitNativeProjectActions(traceId, executionState, nativeToolCalls)))
                .concatWith(Flux.defer(() -> continueIfNecessary(
                        traceId,
                        command,
                        contextOutput,
                        executionState,
                        messages,
                        assistantResponse.toString())));
    }

    /**
     * 将本段 native tool calls 转为 ProjectAction SSE；无调用时留给终态 no-call 判定处理。
     */
    private Flux<StreamEventDto> emitNativeProjectActions(
            String traceId,
            ChatExecutionState executionState,
            List<NativeToolCallEvent> nativeToolCalls) {
        if (!isNativeToolModeEnabled(executionState) || nativeToolCalls == null || nativeToolCalls.isEmpty()) {
            return Flux.empty();
        }
        executionState.recordNativeToolCalls(nativeToolCalls.size());
        if (nativeProjectActionEmitter == null) {
            executionState.recordNativeFailureCode("native_tool_schema_error");
            return Flux.error(nativeToolFailure("native_tool_schema_error", "Native ProjectAction emitter is not configured"));
        }
        String runId = resolveRunId(executionState);
        NativeProjectActionEmissionResult result = nativeProjectActionEmitter.emit(
                traceId,
                runId == null ? traceId : runId,
                nativeToolCalls);
        executionState.recordNativeEmission(
                result.getAcceptedActionCount(),
                result.getRejectedActionCount(),
                result.getFilePaths(),
                result.getContentHashes(),
                result.getValidationCodes());
        if (result.getRejectedActionCount() > 0) {
            executionState.recordNativeFailureCode("native_tool_validation_failed");
        }
        return Flux.fromIterable(result.getEvents());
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
     * 取消态轮询在 boundedElastic 上顺序执行，并收敛为一次终止信号，避免重复取消异常被 Reactor 丢弃。
     */
    private Flux<Long> createCancellationPollingSignal(ChatExecutionState executionState) {
        String runId = resolveRunId(executionState);
        if (runId == null) {
            return Flux.never();
        }
        return pollCancellation(runId)
                .repeatWhenEmpty(repeat -> repeat.delayElements(cancellationPollInterval))
                .flux();
    }

    private Mono<Long> pollCancellation(String runId) {
        return Mono.fromCallable(() -> chatRunStateGateway.isCancelled(runId))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(cancelled -> Boolean.TRUE.equals(cancelled)
                        ? Mono.<Long>error(new ChatRunCancelledException())
                        : Mono.empty());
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
        ChatNativeToolSelection nativeToolSelection = selectNativeToolSelection(command, preparedExecution);
        applyNativeToolWiring(preparedExecution, nativeToolSelection);
        // T07 Block 7：将 LlmExecutionOptions.nativeToolMode 同步到 ChatExecutionState，供后续 segment 直接判定。
        syncNativeToolModeToState(executionState, preparedExecution.getOptions());
        return preparedExecution;
    }

    /**
     * T07 第三阶段子阶段 B：闸门开启时将描述符映射为 ToolSpecification 写回 LlmExecutionOptions，
     * 并把 nativeToolMode 置为 true 供下游 LangChain4jMessageMapper 透传给 LLM。
     * mapper 未注入、options 为空或 specs 为空时都降级为不写回，不重新接回文本项目动作协议。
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
        options.setNativeToolSchemaHash(selection.getToolSchemaHash());
        options.setNativeToolStrictStatus(selection.isStrictMode() ? "strict_supported" : strictStatus(selection));
        if (preparedExecution.getNativeToolMode() == null || !preparedExecution.getNativeToolMode()) {
            log.debug("PreparedExecution nativeToolMode remains immutable; options carry effective native mode");
        }
    }

    /**
     * strictToolCalling 只用于观测，UNKNOWN/UNSUPPORTED 均按普通 schema 下发并继续依赖 validator。
     */
    private String strictStatus(ChatNativeToolSelection selection) {
        String strict = selection == null || selection.getCapabilitySummary() == null
                ? null
                : selection.getCapabilitySummary().get("strictToolCalling");
        if (strict == null || strict.isBlank()) {
            return "strict_unknown";
        }
        return "SUPPORTED".equalsIgnoreCase(strict) ? "strict_supported" : "strict_" + strict.toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * T07 Block 7：将 native tool calling 启用状态从 options 同步到 ChatExecutionState，
     * 仅在 enabled=true 时置位，避免覆盖已启用的状态；null / disabled 路径保持不变。
     * 提升为包可见静态以便单测独立验证，不拼拼依赖主服务实例。
     */
    static boolean syncNativeToolModeToState(ChatExecutionState executionState, LlmExecutionOptions options) {
        if (executionState == null) {
            return false;
        }
        boolean enabled = options != null && options.nativeToolModeEnabled();
        if (enabled) {
            executionState.setNativeToolModeEnabled(true);
            executionState.recordNativeToolSchema(options.getNativeToolSchemaHash());
        }
        return enabled;
    }

    /**
     * 从 PreparedExecution 中取出 capability profile，交由 ChatNativeToolGate 裁决；
     * 未注入 gate 或命中 disabled 条件时统一关闭 native tools，不再消费 legacy 文本项目动作 emitter。
     */
    private ChatNativeToolSelection selectNativeToolSelection(
            ChatExecutionCommand command,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        ModelCapabilityProfile capability = preparedExecution == null
                || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getRuntimeProfile() == null
                ? null
                : preparedExecution.getBridge().getRuntimeProfile().getCapability();
        ChatNativeToolSelection selection;
        if (projectActionNativeModeResolver != null) {
            selection = projectActionNativeModeResolver.resolve(capability);
        } else if (chatNativeToolGate != null) {
            selection = chatNativeToolGate.select(capability);
        } else {
            selection = ChatNativeToolSelection.disabled();
        }
        if (selection.isNativeEnabled()) {
            log.info("ProjectAction native tool calling gate=open, descriptors={}", selection.getToolDescriptors().size());
        } else if (log.isDebugEnabled()) {
            log.debug("ProjectAction native tool calling gate=closed, reason={}", selection.getReasonCode());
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
            String assistantResponse) {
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
            if (isNativeToolModeEnabled(executionState) && executionState.getNativeToolCallCount() <= 0) {
                executionState.recordNativeFailureCode("native_tool_no_call");
                return Flux.error(nativeToolFailure("native_tool_no_call", "Provider did not return native project tool calls"));
            }
            return Flux.empty();
        }
        LlmCallApplicationService.PreparedExecution continuationExecution = prepareStreamingExecution(
                command,
                contextOutput,
                executionState,
                continuationPlan.nextMessages());
        return streamResponseSegments(
                traceId,
                command,
                contextOutput,
                executionState,
                continuationPlan.nextMessages(),
                continuationExecution);
    }

    /**
     * native tool 模式下的主链路故障统一带上契约 code，且绝不回退到文本项目动作协议。
     */
    private BizException nativeToolFailure(String code, String message) {
        return new BizException(
                ErrorCodes.INVALID_REQUEST,
                message,
                details("nativeFailureCode", code));
    }

    /**
     * native 模式判定只读取执行态，避免完成阶段再次解析 provider 或 capability。
     */
    private boolean isNativeToolModeEnabled(ChatExecutionState executionState) {
        return executionState != null && executionState.isNativeToolModeEnabled();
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
            Throwable error) {
        if (executionState == null || !executionState.isResponseStarted() || !executionState.markErrorEmitted()) {
            return Flux.error(error);
        }
        ChatPersistenceSession terminalSession = persistAbnormalTerminal(command, executionState, error);
        java.util.List<StreamEventDto> events = new java.util.ArrayList<>();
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
                assistantContentForPersistence(executionState));
    }

    /**
     * native tools 可只返回 tool calls；无可见说明时按契约保存短摘要而不是空 assistant message。
     */
    private String assistantContentForPersistence(ChatExecutionState executionState) {
        String content = executionState == null ? null : executionState.getAssistantContent();
        if ((content == null || content.isBlank())
                && isNativeToolModeEnabled(executionState)
                && executionState.getNativeToolCallCount() > 0) {
            return "Generated project files via native tool calls.";
        }
        return content;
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
        putIfPresent(metadata, "nativeFailureCode", resolveNativeFailureCode(error));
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

    /**
     * 从受控业务异常 details 中提取 native failure code，供 T06 主流程观测。
     */
    private String resolveNativeFailureCode(Throwable error) {
        if (error instanceof BizException bizException
                && bizException.getDetails() != null
                && bizException.getDetails().get("nativeFailureCode") != null) {
            return String.valueOf(bizException.getDetails().get("nativeFailureCode"));
        }
        return null;
    }

    private void putIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, String.valueOf(value));
        }
    }

    /**
     * runtime metadata 只记录 provider/model/profileId/source 与 native tool 摘要，不再向 chatRun 暴露 legacy credential 细节。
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
        putIfPresent(metadata, "nativeToolMode", executionState.isNativeToolModeEnabled());
        putIfPresent(metadata, "toolCallCount", executionState.getNativeToolCallCount());
        putIfPresent(metadata, "acceptedActionCount", executionState.getNativeAcceptedActionCount());
        putIfPresent(metadata, "rejectedActionCount", executionState.getNativeRejectedActionCount());
        putIfPresent(metadata, "toolSchemaHash", executionState.getNativeToolSchemaHash());
        putIfPresent(metadata, "nativeFailureCode", executionState.getNativeFailureCode());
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
                resolutionTrace == null ? null : resolutionTrace.getCredentialSource());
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
