package com.bolt.workbench.backend.modules.chat.application.react.loop;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.application.react.AgentToolResultMessageAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.AgentStepStopPolicy;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepState;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStopReason;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolCallSnapshot;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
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
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
@RequiredArgsConstructor
public class DefaultReActLoopRunner implements ReActLoopRunner {

    private final ChatStreamV2Mapper chatStreamV2Mapper;
    private final AgentToolResultMessageAssembler agentToolResultMessageAssembler;
    private final AgentStepStopPolicy agentStepStopPolicy;
    private final ChatUsageAccumulator chatUsageAccumulator;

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
        runSession.createStep(stepIndex, null, List.of(), Set.of(), null);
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
        return context.getLlmStreamFactory()
                .apply(preparedExecution)
                .takeUntilOther(cancellationSignal(context))
                .concatMap(event -> mapLlmEvent(context, accumulator, event))
                .concatWith(Flux.defer(() -> continuePlanningIfNecessary(context, messages, accumulator)));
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
                if (toolFailure != null && toolFailure.shouldAutoToolResult()) {
                    accumulator.recordSyntheticToolResultBatch(toToolResultBatch(context, toolFailure));
                }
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
        String submissionId = buildSubmissionId(
                runSession.getRunState().getRunId(),
                stepIndex,
                accumulator.getExpectedToolCallIds());
        runSession.updateStepPlan(
                stepIndex,
                assistantToolCallMessage,
                accumulator.getToolSnapshots(),
                accumulator.getExpectedToolCallIds(),
                submissionId);

        if (accumulator.getSyntheticToolResultBatch() != null) {
            return Mono.just(resumeAfterToolResults(context, messages, accumulator.getSyntheticToolResultBatch(), stepIndex));
        }
        return waitForToolResults(context, messages, accumulator, stepIndex);
    }

    private Mono<Flux<ChatStreamEvent>> waitForToolResults(
            ReActExecutionContext context,
            List<ChatMessage> messages,
            StepAccumulator accumulator,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        Mono<AgentToolResultBatch> waitingMono = runSession.waitForToolResults(stepIndex)
                .timeout(context.getObservationTimeout() == null ? Duration.ofMinutes(5) : context.getObservationTimeout())
                .onErrorMap(java.util.concurrent.TimeoutException.class, error -> {
                    runSession.failRun(stepIndex, AgentStopReason.OBSERVATION_TIMEOUT, "tool_result_timeout", "Tool result timeout");
                    recordStopReason(context, AgentStopReason.OBSERVATION_TIMEOUT.getCode());
                    return new BizException(ErrorCodes.INVALID_REQUEST, "Tool result timeout");
                });
        Flux<ChatStreamEvent> waitingEvent = Flux.just(chatStreamV2Mapper.agentStepWaitingForObservation(
                runSession.getRunState().getRunId(),
                stepIndex,
                accumulator.getToolSnapshots().size()));
        return Mono.just(Flux.concat(
                waitingEvent,
                waitingMono.flatMapMany(toolResultBatch -> resumeAfterToolResults(context, messages, toolResultBatch, stepIndex))));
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
                Flux.just(chatStreamV2Mapper.agentStepObserved(runSession.getRunState().getRunId(), stepIndex)),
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

    private AgentToolResultBatch toToolResultBatch(
            ReActExecutionContext context,
            ToolCallFailureResult failure) {
        String toolCallId = firstNonBlank(failure.getToolCallId(), failure.getActionId());
        Set<String> toolCallIds = toolCallId == null ? Set.of() : Set.of(toolCallId);
        return AgentToolResultBatch.builder()
                .stepIndex(context.getRunSession().getRunState().getCurrentStepIndex())
                .submissionId(buildSubmissionId(
                        context.getRunSession().getRunState().getRunId(),
                        context.getRunSession().getRunState().getCurrentStepIndex(),
                        toolCallIds))
                .toolResults(List.of(AgentToolResultItem.builder()
                        .toolCallId(toolCallId)
                        .status("error")
                        .summary(firstNonBlank(failure.getMessage(), "Tool call validation failed"))
                        .toolName(failure.getToolName())
                        .errorCode(failure.getErrorCode())
                        .errorMessage(failure.getMessage())
                        .build()))
                .workspaceSnapshot(failure.getSafeArgumentsSummary())
                .previewState(Map.of())
                .build();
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
        if (error != null && error.getMessage() != null) {
            String message = error.getMessage().toLowerCase(java.util.Locale.ROOT);
            if (message.contains("cancel")) {
                return AgentStopReason.USER_CANCELLED;
            }
            if (message.contains("timeout")) {
                return AgentStopReason.OBSERVATION_TIMEOUT;
            }
        }
        return AgentStopReason.RUNTIME_ERROR;
    }

    private Flux<Long> cancellationSignal(ReActExecutionContext context) {
        return context.getCancellationSignalSupplier() == null
                ? Flux.never()
                : context.getCancellationSignalSupplier().get();
    }

    private String buildSubmissionId(String runId, int stepIndex, Set<String> toolCallIds) {
        String suffix = (toolCallIds == null || toolCallIds.isEmpty())
                ? "none"
                : String.join("_", toolCallIds);
        return (runId == null ? "run" : runId) + "-step-" + stepIndex + "-tools-" + suffix;
    }

    @lombok.Getter
    private static class StepAccumulator {
        private final StringBuilder assistantTextBuilder = new StringBuilder();
        private final Map<String, LlmToolCall> toolCallsById = new LinkedHashMap<>();
        private AgentToolResultBatch syntheticToolResultBatch;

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

        private List<AgentToolCallSnapshot> getToolSnapshots() {
            return toolCallsById.values().stream()
                    .map(toolCall -> AgentToolCallSnapshot.builder()
                            .toolCallId(toolCall.getToolCallId())
                            .toolName(toolCall.getToolName())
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

        private void recordSyntheticToolResultBatch(AgentToolResultBatch toolResultBatch) {
            this.syntheticToolResultBatch = toolResultBatch;
        }

        private String resolveToolCallId(String toolCallId, Integer toolCallIndex) {
            if (toolCallId != null && !toolCallId.isBlank()) {
                return toolCallId;
            }
            return "tool-call-" + (toolCallIndex == null ? toolCallsById.size() : toolCallIndex);
        }
    }
}
