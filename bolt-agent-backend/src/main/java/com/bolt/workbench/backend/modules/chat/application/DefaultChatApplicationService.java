package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.invocation.ChatLlmInvocationPreparer;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatPersistenceSession;
import com.bolt.workbench.backend.modules.chat.application.react.agent.ReActAgent;
import com.bolt.workbench.backend.modules.chat.application.react.agent.ReActAgentRequest;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolresult.AgentToolResultSubmitCommand;
import com.bolt.workbench.backend.modules.chat.application.persistence.ChatRunRecorder;
import com.bolt.workbench.backend.modules.chat.application.progress.ChatProgressCoordinator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.usage.ChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunStatus;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmTextResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import lombok.extern.slf4j.Slf4j;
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
    private final LlmCallApplicationService llmCallApplicationService;
    private final ChatStreamEventMapper chatStreamEventMapper;
    private final ChatStreamV2Mapper chatStreamV2Mapper = new ChatStreamV2Mapper();
    private final ChatProgressCoordinator chatProgressCoordinator;
    private final ChatContinuationOrchestrator chatContinuationOrchestrator;
    private final ChatPersistenceOrchestrator chatPersistenceOrchestrator;
    private final ChatRunRecorder chatRunRecorder;
    private final ChatRunStateGateway chatRunStateGateway;
    private final ChatUsageAccumulator chatUsageAccumulator;
    private final ChatExceptionMapper chatExceptionMapper;
    private final ReActAgent reActAgent;
    private final ChatLlmInvocationPreparer chatLlmInvocationPreparer;
    private final boolean fakeStreamEnabled;
    private final Duration cancellationPollInterval;

    @Autowired
    public DefaultChatApplicationService(
            FakeChatStreamFactory fakeChatStreamFactory,
            LlmCallApplicationService llmCallApplicationService,
            ChatStreamEventMapper chatStreamEventMapper,
            ChatProgressCoordinator chatProgressCoordinator,
            ChatContinuationOrchestrator chatContinuationOrchestrator,
            ChatPersistenceOrchestrator chatPersistenceOrchestrator,
            ChatRunRecorder chatRunRecorder,
            ChatRunStateGateway chatRunStateGateway,
            ChatUsageAccumulator chatUsageAccumulator,
            ReActAgent reActAgent,
            ChatLlmInvocationPreparer chatLlmInvocationPreparer,
            ChatExceptionMapper chatExceptionMapper,
            @Value("${bolt.chat.fake-stream.enabled:false}") boolean fakeStreamEnabled,
            @Value("${bolt.chat.run-state.cancellation-poll-interval:300ms}") Duration cancellationPollInterval) {
        this.fakeChatStreamFactory = fakeChatStreamFactory;
        this.llmCallApplicationService = llmCallApplicationService;
        this.chatStreamEventMapper = chatStreamEventMapper;
        this.chatProgressCoordinator = chatProgressCoordinator;
        this.chatContinuationOrchestrator = chatContinuationOrchestrator;
        this.chatPersistenceOrchestrator = chatPersistenceOrchestrator;
        this.chatRunRecorder = chatRunRecorder;
        this.chatRunStateGateway = chatRunStateGateway;
        this.chatUsageAccumulator = chatUsageAccumulator;
        this.reActAgent = reActAgent;
        this.chatLlmInvocationPreparer = chatLlmInvocationPreparer;
        this.chatExceptionMapper = chatExceptionMapper;
        this.fakeStreamEnabled = fakeStreamEnabled;
        this.cancellationPollInterval = cancellationPollInterval;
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
     * tool-results POST 入口只委托 react ingest service，保证幂等和步进逻辑不回流到 controller。
     */
    @Override
    public AgentToolResultAcceptResult submitToolResults(AgentToolResultSubmitCommand command) {
        return reActAgent.submitToolResults(command);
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
            markContextPreparedIfNeeded(command, executionState, traceId);
            LlmCallApplicationService.PreparedExecution preparedExecution = chatLlmInvocationPreparer.prepareStreamingExecution(
                    command,
                    contextOutput.contextBuffer(),
                    executionState,
                    contextOutput.messages());
            Flux<ChatStreamEvent> stream = Flux.concat(
                            createRunStartedEventV2(traceId, command, persistenceSession, executionState),
                            streamReactSegmentsV2(
                                    traceId,
                                    command,
                                    contextOutput,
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
            ChatExecutionState executionState,
            List<ChatMessage> messages,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        ReActAgentRequest request = ReActAgentRequest.builder()
                .traceId(traceId)
                .command(command)
                .executionState(executionState)
                .initialMessages(messages)
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(nextMessages -> chatLlmInvocationPreparer.prepareStreamingExecution(
                        command,
                        contextOutput.contextBuffer(),
                        executionState,
                        nextMessages))
                .llmStreamFactory(llmCallApplicationService::streamPreparedEvents)
                .continuationPlanner(nextMessages -> chatContinuationOrchestrator.planNextSegment(
                        command,
                        executionState,
                        command == null ? null : command.getContinuationPolicy(),
                        nextMessages,
                        executionState.getAssistantContent()))
                .cancellationSignalSupplier(() -> createCancellationPollingSignal(executionState))
                .build();
        return reActAgent.run(request);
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
     * usage 可能来自 context、raw SSE usage chunk 或 LangChain4j completion，统一在 run state 中累加。
     */
    private void accumulateUsage(ChatExecutionState executionState, LlmUsage nextUsage) {
        if (executionState == null || nextUsage == null) {
            return;
        }
        executionState.setUsage(chatUsageAccumulator.accumulate(executionState.getUsage(), nextUsage));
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
        markContextPreparedIfNeeded(command, executionState, traceId);
        LlmCallApplicationService.PreparedExecution preparedExecution;
        try {
            preparedExecution = chatLlmInvocationPreparer.prepareStreamingExecution(
                    command,
                    contextOutput.contextBuffer(),
                    executionState,
                    contextOutput.messages());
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
                                contextOutput,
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
        Consumer<LlmTextResult> completionConsumer = result -> recordSegmentCompletion(executionState, result);
        Flux<String> tokenFlux = isNativeToolModeEnabled(executionState)
                ? llmCallApplicationService.streamPreparedExecution(preparedExecution, completionConsumer, ignored -> {
                })
                : llmCallApplicationService.streamPreparedExecution(preparedExecution, completionConsumer);
        return tokenFlux
                .map(token -> mapTokenEvent(traceId, token, executionState, assistantResponse))
                .takeUntilOther(cancellationSignal)
                .concatWith(Flux.defer(() -> continueIfNecessary(
                        traceId,
                        command,
                        contextOutput,
                        executionState,
                        messages,
                        assistantResponse.toString())));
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

    private void recordSegmentCompletion(ChatExecutionState executionState, LlmTextResult result) {
        executionState.recordResponseSegment();
        executionState.recordCompletion(
                new ChatFinishReason(normalizeFinishReason(result == null ? null : result.getFinishReason())),
                chatUsageAccumulator.accumulate(
                        executionState.getUsage(),
                        result == null ? null : result.getUsage()));
    }

    private String resolveTraceId(ChatExecutionCommand command) {
        return command == null || command.getRequestContext() == null
                ? null
                : command.getRequestContext().getTraceId();
    }

    /**
     * 按约定条件接入 Context 模块，并把 progress/annotation/usage 收口为流前缀与后续 prompt 输入。
     */
    private ContextOutput prepareContext(
            ChatExecutionCommand command,
            String traceId,
            ChatPersistenceSession persistenceSession,
            ChatExecutionState executionState) {
        return new ContextOutput(
                safeMessages(command == null ? null : command.getMessages()),
                null,
                List.of(),
                null);
    }

    private boolean shouldPrepareContext(ChatExecutionCommand command) {
        return false;
    }

    private List<ChatMessage> safeMessages(List<ChatMessage> messages) {
        return messages == null ? List.of() : messages;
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
            String traceId) {
        if (!shouldPrepareContext(command) || resolveRunId(executionState) == null) {
            return;
        }
        try {
            chatRunRecorder.markContextPrepared(executionState);
        } catch (Exception ex) {
            log.warn("Failed to mark context prepared, traceId={}, runId={}", traceId, resolveRunId(executionState), ex);
        }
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
        LlmCallApplicationService.PreparedExecution continuationExecution = chatLlmInvocationPreparer.prepareStreamingExecution(
                command,
                contextOutput.contextBuffer(),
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
        CredentialSource credentialSource = executionState.getRuntimeCredentialSource();
        putIfPresent(metadata, "credentialSource", credentialSource == null ? null : credentialSource.name());
        putIfPresent(metadata, "nativeToolMode", executionState.isNativeToolModeEnabled());
        putIfPresent(metadata, "toolCallCount", executionState.getNativeToolCallCount());
        putIfPresent(metadata, "acceptedActionCount", executionState.getNativeAcceptedActionCount());
        putIfPresent(metadata, "rejectedActionCount", executionState.getNativeRejectedActionCount());
        putIfPresent(metadata, "toolSchemaHash", executionState.getNativeToolSchemaHash());
        putIfPresent(metadata, "nativeFailureCode", executionState.getNativeFailureCode());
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
    private record ContextOutput(
            List<ChatMessage> messages,
            String contextBuffer,
            List<StreamEventDto> prefixEvents,
            LlmUsage accumulatedUsage) {}
}
