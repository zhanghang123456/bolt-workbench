package com.bolt.workbench.backend.modules.chat.application.react.loop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.chat.application.continuation.ChatContinuationOrchestrator;
import com.bolt.workbench.backend.modules.chat.application.react.AgentStepStopPolicy;
import com.bolt.workbench.backend.modules.chat.application.react.AgentToolResultMessageAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.LlmToolHistoryCompactor;
import com.bolt.workbench.backend.modules.chat.application.react.context.ContextTokenBudgetManager;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStopReason;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.PendingToolCommandRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolCommandDispatchResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolCommandDispatcher;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestStatus;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestor;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcDisconnectSubscription;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcDispatchedCommand;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcFinalCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureCategory;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.usage.DefaultChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.Disposable;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

class DefaultReActLoopRunnerTest {

    @Test
    void shouldResumeNextStepAfterSyntheticToolResultWithoutWaiting() {
        FakeToolRuntime runtime = new FakeToolRuntime();
        DefaultReActLoopRunner runner = runner();
        AtomicInteger preparedCalls = new AtomicInteger();
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder().build();
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-1")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> {
                    preparedCalls.incrementAndGet();
                    return preparedExecution;
                })
                .llmStreamFactory(ignored -> {
                    if (preparedCalls.get() == 0) {
                        return Flux.just(
                                LlmStreamEvent.toolCallStarted("call-1", 0, "project_write_file"),
                                LlmStreamEvent.toolCallArgumentsDelta("call-1", 0, "project_write_file", "{\"filePath\":\"bad\""),
                                LlmStreamEvent.toolCallCompleted("call-1", 0, "project_write_file", "{\"filePath\":\"bad\"}"));
                    }
                    return Flux.just(LlmStreamEvent.textDelta("done"), LlmStreamEvent.finish("stop"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(
                        false,
                        false,
                        messages))
                .supplementalEventMapper(event -> List.of())
                .autoObservationFailureExtractor(event -> event.getType() == LlmStreamEvent.Type.TOOL_CALL_COMPLETED
                        ? ToolCallFailureResult.builder()
                                .category(ToolCallFailureCategory.INPUT_SCHEMA_ERROR)
                                .toolCallId("call-1")
                                .toolName("project_write_file")
                                .errorCode("TOOL_ARGUMENTS_INVALID")
                                .message("invalid")
                                .build()
                        : null)
                .toolCommandDispatcher(runtime)
                .toolResultIngestor(runtime)
                .cancellationSignalSupplier(Flux::never)
                .build();

        List<ChatStreamEventType> eventTypes = runner.run(context)
                .map(ChatStreamEvent::getType)
                .collectList()
                .block();

        assertEquals(1, preparedCalls.get());
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_STARTED));
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_TOOL_RESULTS_RECEIVED));
        assertTrue(eventTypes.contains(ChatStreamEventType.MESSAGE_DELTA));
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_COMPLETED));
        assertTrue(eventTypes.stream().noneMatch(type -> type == ChatStreamEventType.AGENT_STEP_WAITING_TOOL_RESULTS));
    }

    @Test
    void shouldResumeOnlyAfterAllCommandsInBatchComplete() {
        FakeToolRuntime runtime = new FakeToolRuntime();
        DefaultReActLoopRunner runner = runner();
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder().build();
        AtomicInteger llmCalls = new AtomicInteger();

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-2")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> preparedExecution)
                .llmStreamFactory(ignored -> {
                    int call = llmCalls.getAndIncrement();
                    if (call == 0) {
                        return Flux.just(
                                LlmStreamEvent.toolCallStarted("call-write", 0, "project_write_file"),
                                LlmStreamEvent.toolCallCompleted("call-write", 0, "project_write_file", "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}"),
                                LlmStreamEvent.toolCallStarted("call-cmd", 1, "project_run_command"),
                                LlmStreamEvent.toolCallCompleted("call-cmd", 1, "project_run_command", "{\"command\":\"npm run build\"}"));
                    }
                    return Flux.just(LlmStreamEvent.textDelta("done"), LlmStreamEvent.finish("stop"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(false, false, messages))
                .supplementalEventMapper(event -> List.of())
                .toolCommandDispatcher(runtime)
                .toolResultIngestor(runtime)
                .cancellationSignalSupplier(Flux::never)
                .build();

        AtomicReference<List<ChatStreamEventType>> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Disposable subscription = runner.run(context)
                .map(ChatStreamEvent::getType)
                .collectList()
                .subscribe(resultRef::set, errorRef::set);

        assertEquals(1, llmCalls.get());
        waitUntil(() -> runtime.dispatched.size() == 2);

        runtime.completeSuccess(runSession, runtime.dispatched.get(0), "first done");
        assertEquals(1, llmCalls.get());

        runtime.completeError(runSession, runtime.dispatched.get(1), "COMMAND_EXIT_NONZERO", "second failed");
        waitUntil(() -> resultRef.get() != null || errorRef.get() != null);
        List<ChatStreamEventType> eventTypes = resultRef.get();
        if (errorRef.get() != null) {
            throw new AssertionError(errorRef.get());
        }
        subscription.dispose();

        assertEquals(2, llmCalls.get());
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_WAITING_TOOL_RESULTS));
        assertTrue(eventTypes.contains(ChatStreamEventType.AGENT_STEP_TOOL_RESULTS_RECEIVED));
    }

    @Test
    void shouldFailRunWhenExecutorDisconnects() {
        FakeToolRuntime runtime = new FakeToolRuntime();
        DefaultReActLoopRunner runner = runner();
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder().build();
        AtomicInteger llmCalls = new AtomicInteger();

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-3")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> preparedExecution)
                .llmStreamFactory(ignored -> {
                    int call = llmCalls.getAndIncrement();
                    if (call == 0) {
                        return Flux.just(
                                LlmStreamEvent.toolCallStarted("call-write", 0, "project_write_file"),
                                LlmStreamEvent.toolCallCompleted("call-write", 0, "project_write_file", "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}"));
                    }
                    return Flux.just(LlmStreamEvent.textDelta("recovered"), LlmStreamEvent.finish("stop"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(false, false, messages))
                .supplementalEventMapper(event -> List.of())
                .toolCommandDispatcher(runtime)
                .toolResultIngestor(runtime)
                .cancellationSignalSupplier(Flux::never)
                .build();

        AtomicReference<List<ChatStreamEventType>> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Disposable subscription = runner.run(context)
                .map(ChatStreamEvent::getType)
                .onErrorResume(error -> Flux.empty())
                .collectList()
                .subscribe(resultRef::set, errorRef::set);

        waitUntil(() -> runtime.dispatched.size() == 1);
        runtime.handleExecutorDisconnect(context, 1, "Tool RPC executor disconnected");
        waitUntil(() -> resultRef.get() != null || errorRef.get() != null);
        List<ChatStreamEventType> eventTypes = resultRef.get();
        subscription.dispose();

        assertTrue(runSession.getRunState().isTerminal());
        assertEquals(AgentStopReason.ASSISTANT_FINAL, runSession.getRunState().getStopReason());
        assertEquals(2, llmCalls.get());
        assertTrue(eventTypes != null && eventTypes.contains(ChatStreamEventType.AGENT_STEP_TOOL_RESULTS_RECEIVED));
    }

    @Test
    void shouldResumeAfterMixedTimeoutAndSuccessBatch() {
        FakeToolRuntime runtime = new FakeToolRuntime();
        DefaultReActLoopRunner runner = runner();
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder().build();
        AtomicInteger llmCalls = new AtomicInteger();

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-4")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> preparedExecution)
                .llmStreamFactory(ignored -> {
                    int call = llmCalls.getAndIncrement();
                    if (call == 0) {
                        return Flux.just(
                                LlmStreamEvent.toolCallStarted("call-write", 0, "project_write_file"),
                                LlmStreamEvent.toolCallCompleted("call-write", 0, "project_write_file", "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}"),
                                LlmStreamEvent.toolCallStarted("call-cmd", 1, "project_run_command"),
                                LlmStreamEvent.toolCallCompleted("call-cmd", 1, "project_run_command", "{\"command\":\"npm run build\"}"));
                    }
                    return Flux.just(LlmStreamEvent.textDelta("done"), LlmStreamEvent.finish("stop"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(false, false, messages))
                .supplementalEventMapper(event -> List.of())
                .toolCommandDispatcher(runtime)
                .toolResultIngestor(runtime)
                .cancellationSignalSupplier(Flux::never)
                .build();

        AtomicReference<List<ChatStreamEventType>> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Disposable subscription = runner.run(context)
                .map(ChatStreamEvent::getType)
                .collectList()
                .subscribe(resultRef::set, errorRef::set);

        waitUntil(() -> runtime.dispatched.size() == 2);
        runtime.timeout(runtime.dispatched.get(0));
        runtime.completeSuccess(runSession, runtime.dispatched.get(1), "success");
        waitUntil(() -> resultRef.get() != null || errorRef.get() != null);
        if (errorRef.get() != null) {
            throw new AssertionError(errorRef.get());
        }
        subscription.dispose();

        assertEquals(2, llmCalls.get());
    }

    @Test
    void shouldCancelPendingCommandsWithoutResumingModel() {
        FakeToolRuntime runtime = new FakeToolRuntime();
        DefaultReActLoopRunner runner = runner();
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder().build();
        AtomicInteger llmCalls = new AtomicInteger();
        Sinks.Empty<Long> cancellationSink = Sinks.empty();

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-5")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> preparedExecution)
                .llmStreamFactory(ignored -> {
                    llmCalls.incrementAndGet();
                    return Flux.just(
                            LlmStreamEvent.toolCallStarted("call-write", 0, "project_write_file"),
                            LlmStreamEvent.toolCallCompleted("call-write", 0, "project_write_file", "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(false, false, messages))
                .supplementalEventMapper(event -> List.of())
                .toolCommandDispatcher(runtime)
                .toolResultIngestor(runtime)
                .cancellationSignalSupplier(() -> cancellationSink.asMono().flux())
                .build();

        AtomicReference<List<ChatStreamEventType>> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Disposable subscription = runner.run(context)
                .map(ChatStreamEvent::getType)
                .onErrorResume(error -> Flux.empty())
                .collectList()
                .subscribe(resultRef::set, errorRef::set);

        waitUntil(() -> runtime.dispatched.size() == 1);
        cancellationSink.tryEmitError(new RuntimeException("Chat run cancelled"));
        waitUntil(() -> resultRef.get() != null || errorRef.get() != null);
        subscription.dispose();

        assertEquals(1, llmCalls.get());
        assertTrue(runSession.getRunState().isTerminal());
        assertEquals(AgentStopReason.USER_CANCELLED, runSession.getRunState().getStopReason());
        assertTrue(resultRef.get() == null || !resultRef.get().contains(ChatStreamEventType.AGENT_STEP_TOOL_RESULTS_RECEIVED));
        assertEquals(
                ToolResultIngestStatus.LATE,
                runSession.acceptToolRpcFinalCommand(ToolRpcFinalCommand.builder()
                        .commandId(runtime.dispatched.get(0).getCommandId())
                        .runId(runtime.dispatched.get(0).getRunId())
                        .stepIndex(runtime.dispatched.get(0).getStepIndex())
                        .toolCallId(runtime.dispatched.get(0).getToolCallId())
                        .toolName(runtime.dispatched.get(0).getToolName())
                        .toolResult(AgentToolResultItem.builder()
                                .commandId(runtime.dispatched.get(0).getCommandId())
                                .runId(runtime.dispatched.get(0).getRunId())
                                .stepIndex(runtime.dispatched.get(0).getStepIndex())
                                .toolCallId(runtime.dispatched.get(0).getToolCallId())
                                .toolName(runtime.dispatched.get(0).getToolName())
                                .status("success")
                                .summary("late")
                                .build())
                        .source(ToolRpcFinalCommand.Source.ACTUAL)
                        .build())
                        .getStatus());
    }

    @Test
    void shouldApplyContextBudgetBeforeEachLlmRequest() {
        FakeToolRuntime runtime = new FakeToolRuntime();
        AtomicInteger budgetChecks = new AtomicInteger();
        ContextTokenBudgetManager budgetManager = new ContextTokenBudgetManager(
                prompt -> {
                    budgetChecks.incrementAndGet();
                    return 0L;
                },
                new LlmToolHistoryCompactor(new ObjectMapper()));
        DefaultReActLoopRunner runner = runner(budgetManager);
        ChatExecutionState executionState = ChatExecutionState.builder().build();
        AgentRunSession runSession = new AgentRunSession("run-1", 5);
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder()
                .prompt(new LlmPrompt("system", List.of(LlmPromptMessage.text(LlmPromptRole.USER, "build it"))))
                .build();
        AtomicInteger llmCalls = new AtomicInteger();

        ReActExecutionContext context = ReActExecutionContext.builder()
                .traceId("trace-6")
                .executionState(executionState)
                .runSession(runSession)
                .initialMessages(List.of(new ChatMessage(null, ChatMessageRole.USER, "build it", List.of(), List.of(), List.of(), null)))
                .initialPreparedExecution(preparedExecution)
                .preparedExecutionFactory(messages -> preparedExecution)
                .llmStreamFactory(ignored -> {
                    int call = llmCalls.getAndIncrement();
                    if (call == 0) {
                        return Flux.just(
                                LlmStreamEvent.toolCallStarted("call-write", 0, "project_write_file"),
                                LlmStreamEvent.toolCallCompleted("call-write", 0, "project_write_file", "{\"filePath\":\"src/App.tsx\",\"content\":\"hello\"}"));
                    }
                    return Flux.just(LlmStreamEvent.textDelta("done"), LlmStreamEvent.finish("stop"));
                })
                .continuationPlanner(messages -> new ChatContinuationOrchestrator.ContinuationPlan(false, false, messages))
                .supplementalEventMapper(event -> List.of())
                .toolCommandDispatcher(runtime)
                .toolResultIngestor(runtime)
                .cancellationSignalSupplier(Flux::never)
                .build();

        AtomicReference<List<ChatStreamEvent>> resultRef = new AtomicReference<>();
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        Disposable subscription = runner.run(context)
                .collectList()
                .subscribe(resultRef::set, errorRef::set);

        waitUntil(() -> runtime.dispatched.size() == 1);
        runtime.completeSuccess(runSession, runtime.dispatched.get(0), "done");
        waitUntil(() -> resultRef.get() != null || errorRef.get() != null);
        if (errorRef.get() != null) {
            throw new AssertionError(errorRef.get());
        }
        subscription.dispose();

        assertEquals(2, budgetChecks.get());
        assertEquals(2, llmCalls.get());
    }

    private DefaultReActLoopRunner runner() {
        return runner(new ContextTokenBudgetManager(prompt -> 0L, new LlmToolHistoryCompactor(new ObjectMapper())));
    }

    private DefaultReActLoopRunner runner(ContextTokenBudgetManager budgetManager) {
        return new DefaultReActLoopRunner(
                new ChatStreamV2Mapper(),
                new AgentToolResultMessageAssembler(new ObjectMapper()),
                new AgentStepStopPolicy(),
                new DefaultChatUsageAccumulator(),
                budgetManager);
    }

    private static class FakeToolRuntime implements ToolCommandDispatcher, ToolResultIngestor {

        private final List<ToolRpcDispatchedCommand> dispatched = new ArrayList<>();
        private final Map<String, AgentRunSession> sessionsByCommandId = new LinkedHashMap<>();

        @Override
        public Mono<ToolCommandDispatchResult> dispatch(
                ReActExecutionContext context,
                int stepIndex,
                List<com.bolt.workbench.backend.modules.llm.domain.LlmToolCall> toolCalls,
                Map<String, ToolCallFailureResult> syntheticFailures,
                PendingToolCommandRegistry pendingToolCommandRegistry) {
            List<ToolRpcDispatchedCommand> allCommands = new ArrayList<>();
            List<ToolRpcDispatchedCommand> websocketCommands = new ArrayList<>();
            List<ToolRpcFinalCommand> immediateFinalCommands = new ArrayList<>();
            for (var toolCall : toolCalls) {
                String commandId = context.getRunSession().getRunState().getRunId()
                        + ":step_" + stepIndex + ":" + toolCall.getToolCallId() + ":attempt_1";
                ToolRpcDispatchedCommand command = ToolRpcDispatchedCommand.builder()
                        .commandId(commandId)
                        .runId(context.getRunSession().getRunState().getRunId())
                        .stepIndex(stepIndex)
                        .toolCallId(toolCall.getToolCallId())
                        .toolName(toolCall.getToolName())
                        .arguments(Map.of())
                        .deadlineMs(30_000L)
                        .attempt(1)
                        .build();
                allCommands.add(command);
                sessionsByCommandId.put(commandId, context.getRunSession());
                ToolCallFailureResult failure = syntheticFailures == null ? null : syntheticFailures.get(toolCall.getToolCallId());
                if (failure != null && failure.shouldAutoToolResult()) {
                    immediateFinalCommands.add(ToolRpcFinalCommand.builder()
                            .commandId(commandId)
                            .runId(command.getRunId())
                            .stepIndex(stepIndex)
                            .toolCallId(toolCall.getToolCallId())
                            .toolName(toolCall.getToolName())
                            .toolResult(AgentToolResultItem.builder()
                                    .commandId(commandId)
                                    .runId(command.getRunId())
                                    .stepIndex(stepIndex)
                                    .toolCallId(toolCall.getToolCallId())
                                    .toolName(toolCall.getToolName())
                                    .status("error")
                                    .summary("invalid")
                                    .errorCode("TOOL_ARGUMENTS_INVALID")
                                    .build())
                            .source(ToolRpcFinalCommand.Source.SYNTHETIC)
                            .build());
                    continue;
                }
                websocketCommands.add(command);
                dispatched.add(command);
            }
            pendingToolCommandRegistry.registerStep(stepIndex, allCommands);
            return Mono.just(ToolCommandDispatchResult.builder()
                    .allCommands(allCommands)
                    .websocketCommands(websocketCommands)
                    .immediateFinalCommands(immediateFinalCommands)
                    .disconnectSubscription(ToolRpcDisconnectSubscription.NOOP)
                    .build());
        }

        @Override
        public ToolResultIngestResult ingest(ToolRpcFinalCommand command) {
            throw new UnsupportedOperationException();
        }

        @Override
        public ToolResultIngestResult ingestSynthetic(ToolRpcFinalCommand command) {
            return sessionsByCommandId.get(command.getCommandId()).acceptToolRpcFinalCommand(command);
        }

        @Override
        public ToolResultIngestResult timeout(ToolRpcDispatchedCommand command) {
            return sessionsByCommandId.get(command.getCommandId()).acceptToolRpcFinalCommand(ToolRpcFinalCommand.builder()
                    .commandId(command.getCommandId())
                    .runId(command.getRunId())
                    .stepIndex(command.getStepIndex())
                    .toolCallId(command.getToolCallId())
                    .toolName(command.getToolName())
                    .toolResult(AgentToolResultItem.builder()
                            .commandId(command.getCommandId())
                            .runId(command.getRunId())
                            .stepIndex(command.getStepIndex())
                            .toolCallId(command.getToolCallId())
                            .toolName(command.getToolName())
                            .status("timeout")
                            .summary("Tool command timed out")
                            .errorCode("TOOL_TIMEOUT")
                            .build())
                    .source(ToolRpcFinalCommand.Source.TIMED_OUT)
                    .build());
        }

        @Override
        public ToolResultIngestResult disconnect(ToolRpcDispatchedCommand command) {
            return sessionsByCommandId.get(command.getCommandId()).acceptToolRpcFinalCommand(ToolRpcFinalCommand.builder()
                    .commandId(command.getCommandId())
                    .runId(command.getRunId())
                    .stepIndex(command.getStepIndex())
                    .toolCallId(command.getToolCallId())
                    .toolName(command.getToolName())
                    .toolResult(AgentToolResultItem.builder()
                            .commandId(command.getCommandId())
                            .runId(command.getRunId())
                            .stepIndex(command.getStepIndex())
                            .toolCallId(command.getToolCallId())
                            .toolName(command.getToolName())
                            .status("error")
                            .summary("Tool RPC executor disconnected")
                            .errorCode("EXECUTOR_DISCONNECTED")
                            .build())
                    .source(ToolRpcFinalCommand.Source.DISCONNECTED)
                    .build());
        }

        @Override
        public void handleExecutorDisconnect(ReActExecutionContext context, int stepIndex, String reason) {
            List<ToolRpcDispatchedCommand> pendingCommands = context.getRunSession()
                    .getStep(stepIndex)
                    .getPendingToolCommandRegistry()
                    .activePendingCommands(stepIndex);
            for (ToolRpcDispatchedCommand pendingCommand : pendingCommands) {
                disconnect(pendingCommand);
            }
        }

        @Override
        public void cancelActiveCommands(ReActExecutionContext context, int stepIndex, String reason) {
            context.getRunSession().getStep(stepIndex).getPendingToolCommandRegistry().disposeStep(stepIndex);
            context.getRunSession().clearWaitingToolResults(stepIndex);
        }

        private void completeSuccess(AgentRunSession session, ToolRpcDispatchedCommand command, String summary) {
            session.acceptToolRpcFinalCommand(ToolRpcFinalCommand.builder()
                    .commandId(command.getCommandId())
                    .runId(command.getRunId())
                    .stepIndex(command.getStepIndex())
                    .toolCallId(command.getToolCallId())
                    .toolName(command.getToolName())
                    .toolResult(AgentToolResultItem.builder()
                            .commandId(command.getCommandId())
                            .runId(command.getRunId())
                            .stepIndex(command.getStepIndex())
                            .toolCallId(command.getToolCallId())
                            .toolName(command.getToolName())
                            .status("success")
                            .summary(summary)
                            .build())
                    .source(ToolRpcFinalCommand.Source.ACTUAL)
                    .build());
        }

        private void completeError(AgentRunSession session, ToolRpcDispatchedCommand command, String errorCode, String summary) {
            session.acceptToolRpcFinalCommand(ToolRpcFinalCommand.builder()
                    .commandId(command.getCommandId())
                    .runId(command.getRunId())
                    .stepIndex(command.getStepIndex())
                    .toolCallId(command.getToolCallId())
                    .toolName(command.getToolName())
                    .toolResult(AgentToolResultItem.builder()
                            .commandId(command.getCommandId())
                            .runId(command.getRunId())
                            .stepIndex(command.getStepIndex())
                            .toolCallId(command.getToolCallId())
                            .toolName(command.getToolName())
                            .status("error")
                            .summary(summary)
                            .errorCode(errorCode)
                            .build())
                    .source(ToolRpcFinalCommand.Source.ACTUAL)
                    .build());
        }
    }

    private void waitUntil(Check check) {
        long deadline = System.currentTimeMillis() + 2000L;
        while (System.currentTimeMillis() < deadline) {
            if (check.ok()) {
                return;
            }
            try {
                Thread.sleep(10L);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new AssertionError(ex);
            }
        }
        throw new AssertionError("Condition not met before timeout");
    }

    @FunctionalInterface
    private interface Check {

        boolean ok();
    }
}
