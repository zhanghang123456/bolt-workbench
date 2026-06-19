package com.bolt.workbench.backend.modules.chat.application.react.loop;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.AgentToolResultMessageAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.AgentStepStopPolicy;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepState;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStopReason;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolCallSnapshot;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.react.context.ContextBudgetResult;
import com.bolt.workbench.backend.modules.chat.application.react.context.ContextTokenBudgetManager;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.PendingToolCommandRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolCommandDispatchResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestStatus;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcDisconnectSubscription;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.application.usage.ChatUsageAccumulator;
import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
@RequiredArgsConstructor
@Slf4j
public class DefaultReActLoopRunner implements ReActLoopRunner {

    private final ChatStreamV2Mapper chatStreamV2Mapper;
    private final AgentToolResultMessageAssembler agentToolResultMessageAssembler;
    private final AgentStepStopPolicy agentStepStopPolicy;
    private final ChatUsageAccumulator chatUsageAccumulator;
    private final ContextTokenBudgetManager contextTokenBudgetManager;

    @Override
    public Flux<ChatStreamEvent> run(ReActExecutionContext context) {
        return executeStep(context, context.getInitialMessages(), 1);
    }

    private Flux<ChatStreamEvent> executeStep(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        StepAccumulator accumulator = new StepAccumulator();
        runSession.createStep(stepIndex, null, List.of(), Set.of(), List.of(), null);
        Flux<ChatStreamEvent> createdEvent = Flux.just(chatStreamV2Mapper.agentStepCreated(
                runSession.getRunState().getRunId(),
                stepIndex));
        Flux<ChatStreamEvent> planEvents = streamPlanningSegments(
                context,
                messages,
                accumulator,
                resolvePreparedExecution(context, messages, stepIndex));
        return Flux.concat(createdEvent, planEvents)
                .concatWith(Mono.defer(() -> finalizeStep(context, messages, accumulator, stepIndex)).flatMapMany(events -> events))
                .onErrorResume(error -> emitStepFailure(context, stepIndex, error));
    }

    private LlmCallApplicationService.PreparedExecution resolvePreparedExecution(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            int stepIndex) {
        if (stepIndex == 1 && context.getInitialPreparedExecution() != null) {
            return context.getInitialPreparedExecution();
        }
        return context.getPreparedExecutionFactory().apply(messages);
    }

    private Flux<ChatStreamEvent> streamPlanningSegments(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            StepAccumulator accumulator,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        LlmCallApplicationService.PreparedExecution budgetedExecution = applyContextBudget(preparedExecution);
        return context.getLlmStreamFactory()
                .apply(budgetedExecution)
                .takeUntilOther(cancellationSignal(context))
                .concatMap(event -> mapLlmEvent(context, accumulator, event))
                .concatWith(Flux.defer(() -> continuePlanningIfNecessary(context, messages, accumulator)));
    }

    private LlmCallApplicationService.PreparedExecution applyContextBudget(
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (preparedExecution == null || preparedExecution.getPrompt() == null || contextTokenBudgetManager == null) {
            return preparedExecution;
        }
        ContextBudgetResult budgetResult = contextTokenBudgetManager.preparePrompt(preparedExecution.getPrompt());
        return LlmCallApplicationService.PreparedExecution.builder()
                .requestContext(preparedExecution.getRequestContext())
                .useCase(preparedExecution.getUseCase())
                .prompt(budgetResult.prompt())
                .options(preparedExecution.getOptions())
                .bridge(preparedExecution.getBridge())
                .nativeToolMode(preparedExecution.getNativeToolMode())
                .build();
    }

    private Flux<ChatStreamEvent> mapLlmEvent(
            ReActExecutionContext context,
            StepAccumulator accumulator,
            LlmStreamEvent event) {
        if (event == null || event.getType() == null) {
            return Flux.empty();
        }
        ChatExecutionState executionState = context.getExecutionState();
        return switch (event.getType()) {
            case TEXT_DELTA -> {
                String delta = event.getDelta();
                accumulator.appendAssistantText(delta);
                executionState.appendAssistantContent(delta);
                executionState.recordSegment();
                yield Flux.just(chatStreamV2Mapper.messageDelta(resolveAssistantMessageId(executionState), delta));
            }
            case REASONING_DELTA -> Flux.empty();
            case USAGE -> {
                accumulateUsage(executionState, event.getUsage());
                yield Flux.empty();
            }
            case TOOL_CALL_STARTED -> {
                accumulator.startToolCall(event.getToolCallId(), event.getToolCallIndex(), event.getToolName());
                yield Flux.just(chatStreamV2Mapper.toolCallStarted(event.getToolCallId(), event.getToolName()));
            }
            case TOOL_CALL_ARGUMENTS_DELTA -> {
                accumulator.appendToolArguments(
                        event.getToolCallId(),
                        event.getToolCallIndex(),
                        event.getToolName(),
                        event.getArgumentsDelta());
                yield Flux.fromIterable(mapSupplementalEvents(context, event));
            }
            case TOOL_CALL_COMPLETED -> {
                accumulator.completeToolCall(
                        event.getToolCallId(),
                        event.getToolCallIndex(),
                        event.getToolName(),
                        event.getArgumentsDelta());
                executionState.recordNativeToolCalls(1);
                List<ChatStreamEvent> supplementalEvents = mapSupplementalEvents(context, event);
                ToolCallFailureResult toolFailure = resolveAutoToolResultFailure(context, event);
                accumulator.recordSyntheticFailure(toolFailure);
                yield Flux.concat(
                        Flux.fromIterable(supplementalEvents),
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

    private void accumulateUsage(ChatExecutionState executionState, LlmUsage nextUsage) {
        if (executionState == null || nextUsage == null) {
            return;
        }
        executionState.setUsage(chatUsageAccumulator.accumulate(executionState.getUsage(), nextUsage));
    }

    private Flux<ChatStreamEvent> continuePlanningIfNecessary(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            StepAccumulator accumulator) {
        if (accumulator.hasToolCalls()) {
            return Flux.empty();
        }
        if (context.getContinuationPlanner() == null) {
            return Flux.empty();
        }
        var continuationPlan = context.getContinuationPlanner().apply(messages);
        if (continuationPlan == null || !continuationPlan.shouldContinue()) {
            return Flux.empty();
        }
        if (continuationPlan.maxSegmentsReached()) {
            return Flux.error(new BizException(ErrorCodes.INVALID_REQUEST, "Cannot continue message: Maximum segments reached"));
        }
        return streamPlanningSegments(
                context,
                continuationPlan.nextMessages(),
                accumulator,
                context.getPreparedExecutionFactory().apply(continuationPlan.nextMessages()));
    }

    private Mono<Flux<ChatStreamEvent>> finalizeStep(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            StepAccumulator accumulator,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        AgentStopReason assistantFinalReason = agentStepStopPolicy.assistantFinalReason(accumulator.hasToolCalls());
        if (assistantFinalReason != null) {
            runSession.completeStep(stepIndex, assistantFinalReason);
            runSession.completeRun(assistantFinalReason);
            recordStopReason(context, assistantFinalReason.getCode());
            return Mono.just(Flux.just(chatStreamV2Mapper.agentStepCompleted(
                    runSession.getRunState().getRunId(),
                    stepIndex,
                    assistantFinalReason.getCode())));
        }

        ChatMessage assistantToolCallMessage = agentToolResultMessageAssembler.toAssistantToolCallMessage(
                accumulator.getAssistantText(),
                accumulator.getStructuredToolCalls());
        PendingToolCommandRegistry pendingRegistry = new PendingToolCommandRegistry(runSession.getRunState().getRunId());
        return context.getToolCommandDispatcher().dispatch(
                context,
                stepIndex,
                accumulator.getStructuredToolCalls(),
                accumulator.getSyntheticFailuresByToolCallId(),
                pendingRegistry)
                .flatMap(dispatchResult -> {
                    runSession.updateStepPlan(
                            stepIndex,
                            assistantToolCallMessage,
                            accumulator.getToolSnapshots(dispatchResult),
                            accumulator.getExpectedToolCallIds(),
                            dispatchResult.getAllCommands().stream().map(command -> command.getCommandId()).toList(),
                            pendingRegistry);
                    Mono<AgentToolResultBatch> waitingMono = runSession.waitForToolResults(stepIndex);

                    for (var immediateFinalCommand : dispatchResult.getImmediateFinalCommands()) {
                        ToolResultIngestResult ingestResult = context.getToolResultIngestor().ingestSynthetic(immediateFinalCommand);
                        if (ingestResult.getStatus() == ToolResultIngestStatus.REJECTED) {
                            return Mono.error(new InvalidRequestException(firstNonBlank(
                                    ingestResult.getReason(),
                                    "Synthetic Tool RPC result was rejected")));
                        }
                    }
                    if (!dispatchResult.hasWebSocketCommands()) {
                        AgentToolResultBatch batch = runSession.getStep(stepIndex).getToolResultBatch();
                        if (batch == null) {
                            return Mono.error(new InvalidRequestException("Tool RPC batch did not complete"));
                        }
                        return Mono.just(resumeAfterToolResults(context, messages, batch, stepIndex));
                    }
                    return waitForToolResults(
                            context,
                            messages,
                            dispatchResult.getDisconnectSubscription(),
                            stepIndex,
                            waitingMono);
                });
    }

    private Mono<Flux<ChatStreamEvent>> waitForToolResults(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            ToolRpcDisconnectSubscription disconnectSubscription,
            int stepIndex,
            Mono<AgentToolResultBatch> waitingMono) {
        AgentRunSession runSession = context.getRunSession();
        Mono<AgentToolResultBatch> guardedWaitingMono = Mono.firstWithSignal(
                        waitingMono,
                        cancellationGuard(context, stepIndex))
                .doFinally(signalType -> disconnectSubscription.close())
                .timeout(context.getObservationTimeout() == null ? Duration.ofMinutes(5) : context.getObservationTimeout())
                .onErrorMap(java.util.concurrent.TimeoutException.class, error -> {
                    runSession.failRun(stepIndex, AgentStopReason.OBSERVATION_TIMEOUT, "tool_result_timeout", "Tool result timeout");
                    recordStopReason(context, AgentStopReason.OBSERVATION_TIMEOUT.getCode());
                    return new BizException(ErrorCodes.INVALID_REQUEST, "Tool result timeout");
                });
        Flux<ChatStreamEvent> waitingEvent = Flux.just(chatStreamV2Mapper.agentStepWaitingForToolResults(
                runSession.getRunState().getRunId(),
                stepIndex,
                runSession.getStep(stepIndex).getToolCalls().size()));
        return Mono.just(Flux.concat(
                waitingEvent,
                guardedWaitingMono.flatMapMany(toolResultBatch -> resumeAfterToolResults(context, messages, toolResultBatch, stepIndex))));
    }

    private Mono<AgentToolResultBatch> cancellationGuard(ReActExecutionContext context, int stepIndex) {
        return cancellationSignal(context)
                .next()
                .flatMap(ignored -> Mono.<AgentToolResultBatch>never())
                .onErrorResume(error -> {
                    if (!isCancellationError(error)) {
                        return Mono.error(error);
                    }
                    context.getToolCommandDispatcher().cancelActiveCommands(context, stepIndex, "cancelled");
                    return Mono.error(error);
                });
    }

    private Flux<ChatStreamEvent> resumeAfterToolResults(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            AgentToolResultBatch toolResultBatch,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        AgentStepState stepState = runSession.getStep(stepIndex);
        AgentStopReason nextStopReason = agentStepStopPolicy.afterToolResults(runSession.getRunState(), toolResultBatch);
        Flux<ChatStreamEvent> completedEvent = Flux.concat(
                Flux.just(chatStreamV2Mapper.agentStepToolResultsReceived(runSession.getRunState().getRunId(), stepIndex)),
                Flux.just(chatStreamV2Mapper.agentStepCompleted(
                        runSession.getRunState().getRunId(),
                        stepIndex,
                        nextStopReason == null ? null : nextStopReason.getCode())));
        if (nextStopReason != null) {
            runSession.completeStep(stepIndex, nextStopReason);
            runSession.completeRun(nextStopReason);
            recordStopReason(context, nextStopReason.getCode());
            return completedEvent;
        }
        log.info(
                "tool.step.resume runId={} stepIndex={} commandIds={}",
                runSession.getRunState().getRunId(),
                stepIndex,
                toolResultBatch == null ? List.of() : toolResultBatch.getFinalCommandIds());
        List<ChatMessage> nextMessages = agentToolResultMessageAssembler.appendToolResults(
                messages,
                stepState.getAssistantToolCallMessage(),
                toolResultBatch);
        return Flux.concat(completedEvent, executeStep(context, nextMessages, stepIndex + 1));
    }

    private String resolveAssistantMessageId(ChatExecutionState executionState) {
        if (executionState == null || executionState.getRunId() == null || executionState.getRunId().asLong() == null) {
            return "assistant-react";
        }
        return "assistant-" + executionState.getRunId().asLong();
    }

    private String normalizeFinishReason(String finishReason) {
        return finishReason == null || finishReason.isBlank() ? "unknown" : finishReason;
    }

    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    private List<ChatStreamEvent> mapSupplementalEvents(ReActExecutionContext context, LlmStreamEvent event) {
        return context.getSupplementalEventMapper() == null ? List.of() : context.getSupplementalEventMapper().apply(event);
    }

    private ToolCallFailureResult resolveAutoToolResultFailure(ReActExecutionContext context, LlmStreamEvent event) {
        return context.getAutoObservationFailureExtractor() == null
                ? null
                : context.getAutoObservationFailureExtractor().apply(event);
    }

    private void recordStopReason(ReActExecutionContext context, String stopReason) {
        if (context.getStopReasonRecorder() != null) {
            context.getStopReasonRecorder().accept(stopReason);
        }
    }

    private Flux<ChatStreamEvent> emitStepFailure(ReActExecutionContext context, int stepIndex, Throwable error) {
        AgentStopReason stopReason = classifyStopReason(error);
        String failureCode = stopReason.getCode();
        String failureMessage = error == null || error.getMessage() == null ? "React step failed" : error.getMessage();
        context.getRunSession().failRun(stepIndex, stopReason, failureCode, failureMessage);
        recordStopReason(context, stopReason.getCode());
        return Flux.just(chatStreamV2Mapper.agentStepFailed(
                        context.getRunSession().getRunState().getRunId(),
                        stepIndex,
                        stopReason.getCode(),
                        failureCode))
                .concatWith(Flux.error(error));
    }

    private AgentStopReason classifyStopReason(Throwable error) {
        if (isCancellationError(error)) {
            return AgentStopReason.USER_CANCELLED;
        }
        if (error != null && error.getMessage() != null) {
            String message = error.getMessage().toLowerCase(java.util.Locale.ROOT);
            if (message.contains("timeout")) {
                return AgentStopReason.OBSERVATION_TIMEOUT;
            }
        }
        return AgentStopReason.RUNTIME_ERROR;
    }

    private boolean isCancellationError(Throwable error) {
        return error != null
                && error.getMessage() != null
                && error.getMessage().toLowerCase(java.util.Locale.ROOT).contains("cancel");
    }

    private Flux<Long> cancellationSignal(ReActExecutionContext context) {
        return context.getCancellationSignalSupplier() == null
                ? Flux.never()
                : context.getCancellationSignalSupplier().get();
    }

    @lombok.Getter
    private static class StepAccumulator {
        private final StringBuilder assistantTextBuilder = new StringBuilder();
        private final Map<String, LlmToolCall> toolCallsById = new LinkedHashMap<>();
        private final Map<String, ToolCallFailureResult> syntheticFailuresByToolCallId = new LinkedHashMap<>();

        private void appendAssistantText(String delta) {
            if (delta != null) {
                assistantTextBuilder.append(delta);
            }
        }

        private void startToolCall(String toolCallId, Integer toolCallIndex, String toolName) {
            toolCall(toolCallId, toolCallIndex, toolName);
        }

        private void appendToolArguments(String toolCallId, Integer toolCallIndex, String toolName, String argumentsDelta) {
            LlmToolCall toolCall = toolCall(toolCallId, toolCallIndex, toolName);
            String current = toolCall.getArgumentsJson() == null ? "" : toolCall.getArgumentsJson();
            toolCall.setArgumentsJson(current + (argumentsDelta == null ? "" : argumentsDelta));
        }

        private void completeToolCall(String toolCallId, Integer toolCallIndex, String toolName, String argumentsJson) {
            LlmToolCall toolCall = toolCall(toolCallId, toolCallIndex, toolName);
            toolCall.setArgumentsJson(argumentsJson);
        }

        private LlmToolCall toolCall(String toolCallId, Integer toolCallIndex, String toolName) {
            String stableId = resolveToolCallId(toolCallId, toolCallIndex);
            return toolCallsById.computeIfAbsent(stableId, ignored -> LlmToolCall.builder()
                    .toolCallId(stableId)
                    .toolCallIndex(toolCallIndex)
                    .toolName(toolName)
                    .build());
        }

        private boolean hasToolCalls() {
            return !toolCallsById.isEmpty();
        }

        private List<AgentToolCallSnapshot> getToolSnapshots(ToolCommandDispatchResult dispatchResult) {
            Map<String, String> commandIdsByToolCallId = new LinkedHashMap<>();
            if (dispatchResult != null && dispatchResult.getAllCommands() != null) {
                dispatchResult.getAllCommands().forEach(command -> commandIdsByToolCallId.put(command.getToolCallId(), command.getCommandId()));
            }
            return toolCallsById.values().stream()
                    .map(toolCall -> AgentToolCallSnapshot.builder()
                            .toolCallId(toolCall.getToolCallId())
                            .toolName(toolCall.getToolName())
                            .commandId(commandIdsByToolCallId.get(toolCall.getToolCallId()))
                            .build())
                    .toList();
        }

        private List<LlmToolCall> getStructuredToolCalls() {
            return toolCallsById.values().stream()
                    .map(toolCall -> LlmToolCall.builder()
                            .toolCallId(toolCall.getToolCallId())
                            .toolCallIndex(toolCall.getToolCallIndex())
                            .toolName(toolCall.getToolName())
                            .argumentsJson(toolCall.getArgumentsJson())
                            .build())
                    .toList();
        }

        private Set<String> getExpectedToolCallIds() {
            return new LinkedHashSet<>(toolCallsById.keySet());
        }

        private String getAssistantText() {
            return assistantTextBuilder.toString();
        }

        private void recordSyntheticFailure(ToolCallFailureResult failure) {
            if (failure == null) {
                return;
            }
            String toolCallId = resolveToolCallId(failure.getToolCallId(), null);
            syntheticFailuresByToolCallId.put(toolCallId, failure);
        }

        private String resolveToolCallId(String toolCallId, Integer toolCallIndex) {
            if (toolCallId != null && !toolCallId.isBlank()) {
                return toolCallId;
            }
            return "tool-call-" + (toolCallIndex == null ? toolCallsById.size() : toolCallIndex);
        }
    }
}
