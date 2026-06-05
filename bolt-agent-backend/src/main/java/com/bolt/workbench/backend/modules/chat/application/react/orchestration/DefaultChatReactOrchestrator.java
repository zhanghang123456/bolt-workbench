package com.bolt.workbench.backend.modules.chat.application.react.orchestration;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.application.react.dispatch.AgentObservationMessageAssembler;
import com.bolt.workbench.backend.modules.chat.application.react.policy.AgentStepStopPolicy;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunSession;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepState;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStopReason;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolCallSnapshot;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ToolCallFailureResult;
import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamV2Mapper;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 默认 ReAct 编排器负责 step 四态、observation 等待与下一步续跑，不直接触碰 Web DTO。
 */
@Service
@RequiredArgsConstructor
public class DefaultChatReactOrchestrator implements ChatReactOrchestrator {

    private final ChatStreamV2Mapper chatStreamV2Mapper;
    private final AgentObservationMessageAssembler agentObservationMessageAssembler;
    private final AgentStepStopPolicy agentStepStopPolicy;

    /**
     * 以递归方式推进 step，保证同一 run 在 observation 到达前保持打开状态。
     */
    @Override
    public Flux<ChatStreamEvent> orchestrate(ChatReactExecutionContext context) {
        return executeStep(context, context.getInitialMessages(), 1);
    }

    /**
     * 单个 step 先创建四态快照，再执行 LLM 规划段并决定是否等待 observation 或直接结束。
     */
    private Flux<ChatStreamEvent> executeStep(
            ChatReactExecutionContext context,
            List<ChatMessage> messages,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        StepAccumulator accumulator = new StepAccumulator();
        AgentStepState stepState = runSession.createStep(stepIndex, null, List.of());
        Flux<ChatStreamEvent> createdEvent = Flux.just(chatStreamV2Mapper.agentStepCreated(
                runSession.getRunState().getRunId(),
                stepIndex));
        Flux<ChatStreamEvent> planEvents = streamPlanningSegments(
                context,
                messages,
                stepState,
                accumulator,
                context.getPreparedExecutionFactory().apply(messages));
        return Flux.concat(createdEvent, planEvents)
                .concatWith(Mono.defer(() -> finalizeStep(context, messages, stepState, accumulator, stepIndex)).flatMapMany(events -> events))
                .onErrorResume(error -> emitStepFailure(context, stepIndex, error));
    }

    /**
     * 规划段默认沿用当前 PreparedExecution，命中 length 续写时只在本 step 内继续，不额外创建中间态。
     */
    private Flux<ChatStreamEvent> streamPlanningSegments(
            ChatReactExecutionContext context,
            List<ChatMessage> messages,
            AgentStepState stepState,
            StepAccumulator accumulator,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        return context.getLlmStreamFactory()
                .apply(preparedExecution)
                .takeUntilOther(cancellationSignal(context))
                .concatMap(event -> mapLlmEvent(context, stepState, accumulator, event))
                .concatWith(Flux.defer(() -> continuePlanningIfNecessary(context, messages, stepState, accumulator)));
    }

    /**
     * TEXT_DELTA 继续走 message.delta，tool 事件只记录最小 batch 摘要并透传现有 `tool.call.*`。
     */
    private Flux<ChatStreamEvent> mapLlmEvent(
            ChatReactExecutionContext context,
            AgentStepState stepState,
            StepAccumulator accumulator,
            LlmStreamEvent event) {
        if (event == null || event.getType() == null) {
            return Flux.empty();
        }
        ChatExecutionState executionState = context.getExecutionState();
        return switch (event.getType()) {
            case TEXT_DELTA -> {
                String delta = event.getDelta();
                accumulator.appendAssistantDecision(delta);
                executionState.appendAssistantContent(delta);
                executionState.recordSegment();
                yield Flux.just(chatStreamV2Mapper.messageDelta(resolveAssistantMessageId(executionState), delta));
            }
            case REASONING_DELTA, USAGE -> Flux.empty();
            case TOOL_CALL_STARTED -> {
                accumulator.addToolCall(event.getToolCallId(), event.getToolName());
                yield Flux.just(chatStreamV2Mapper.toolCallStarted(event.getToolCallId(), event.getToolName()));
            }
            case TOOL_CALL_ARGUMENTS_DELTA -> Flux.fromIterable(mapSupplementalEvents(context, event));
            case TOOL_CALL_COMPLETED -> {
                executionState.recordNativeToolCalls(1);
                List<ChatStreamEvent> supplementalEvents = mapSupplementalEvents(context, event);
                ToolCallFailureResult toolFailure = resolveAutoObservationFailure(context, event);
                if (toolFailure != null && toolFailure.shouldAutoObservation()) {
                    accumulator.recordAutoObservationFailure(toObservationBatch(stepState.getStepIndex(), toolFailure));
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

    /**
     * 无 tool call 时按 continuation 计划在本 step 内续写；一旦出现 tool batch 就交给 observation 闭环。
     */
    private Flux<ChatStreamEvent> continuePlanningIfNecessary(
            ChatReactExecutionContext context,
            List<ChatMessage> messages,
            AgentStepState stepState,
            StepAccumulator accumulator) {
        if (!accumulator.getToolBatch().isEmpty()) {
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
                stepState,
                accumulator,
                context.getPreparedExecutionFactory().apply(continuationPlan.nextMessages()));
    }

    /**
     * 规划段结束后根据是否有 tool batch 在四态之间收口，并在需要时挂起等待 observation。
     */
    private Mono<Flux<ChatStreamEvent>> finalizeStep(
            ChatReactExecutionContext context,
            List<ChatMessage> messages,
            AgentStepState stepState,
            StepAccumulator accumulator,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        ChatExecutionState executionState = context.getExecutionState();
        stepState = runSession.getStep(stepIndex);
        AgentStopReason assistantFinalReason = agentStepStopPolicy.assistantFinalReason(!accumulator.getToolBatch().isEmpty());
        if (assistantFinalReason != null) {
            runSession.completeStep(stepIndex, assistantFinalReason);
            runSession.completeRun(assistantFinalReason);
            recordStopReason(context, assistantFinalReason.getCode());
            return Mono.just(Flux.just(chatStreamV2Mapper.agentStepCompleted(
                    runSession.getRunState().getRunId(),
                    stepIndex,
                    assistantFinalReason.getCode())));
        }
        if (accumulator.getAutoObservationBatch() != null) {
            return Mono.just(resumeAfterObservation(
                    context,
                    messages,
                    accumulator.getAutoObservationBatch(),
                    stepIndex));
        }
        return waitForObservation(context, messages, accumulator, stepIndex);
    }

    /**
     * 当前 step 进入 WAITING_FOR_OBSERVATION 后挂起，直到 observation POST 或超时/取消让 run 收口。
     */
    private Mono<Flux<ChatStreamEvent>> waitForObservation(
            ChatReactExecutionContext context,
            List<ChatMessage> messages,
            StepAccumulator accumulator,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        runSession.updateStepPlan(stepIndex, accumulator.getAssistantDecision(), List.copyOf(accumulator.getToolBatch()));
        Mono<AgentObservationBatch> waitingMono = runSession.waitForObservation(stepIndex)
                .timeout(context.getObservationTimeout() == null ? Duration.ofMinutes(5) : context.getObservationTimeout())
                .onErrorMap(java.util.concurrent.TimeoutException.class, error -> {
                    runSession.failRun(stepIndex, AgentStopReason.OBSERVATION_TIMEOUT, "observation_timeout", "Observation timeout");
                    recordStopReason(context, AgentStopReason.OBSERVATION_TIMEOUT.getCode());
                    return new BizException(ErrorCodes.INVALID_REQUEST, "Observation timeout");
                });
        Flux<ChatStreamEvent> waitingEvent = Flux.just(chatStreamV2Mapper.agentStepWaitingForObservation(
                runSession.getRunState().getRunId(),
                stepIndex,
                accumulator.getToolBatch().size()));
        return Mono.just(Flux.concat(
                waitingEvent,
                waitingMono.flatMapMany(observationBatch -> resumeAfterObservation(context, messages, observationBatch, stepIndex))));
    }

    /**
     * observation 到达后直接以 COMPLETED 收口当前 step，并决定是否进入下一步或结束 run。
     */
    private Flux<ChatStreamEvent> resumeAfterObservation(
            ChatReactExecutionContext context,
            List<ChatMessage> messages,
            AgentObservationBatch observationBatch,
            int stepIndex) {
        AgentRunSession runSession = context.getRunSession();
        AgentStepState stepState = runSession.getStep(stepIndex);
        AgentStopReason nextStopReason = agentStepStopPolicy.afterObservation(runSession.getRunState(), observationBatch);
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
        List<ChatMessage> nextMessages = agentObservationMessageAssembler.appendObservation(
                messages,
                stepState.getAssistantDecision(),
                observationBatch,
                stepState.getObservationFeedback());
        return Flux.concat(completedEvent, executeStep(context, nextMessages, stepIndex + 1));
    }

    /**
     * assistantMessageId 在多 step 中保持稳定占位，避免前端把每个 step 误认为一条新消息。
     */
    private String resolveAssistantMessageId(ChatExecutionState executionState) {
        if (executionState == null || executionState.getRunId() == null || executionState.getRunId().asLong() == null) {
            return "assistant-react";
        }
        return "assistant-" + executionState.getRunId().asLong();
    }

    /**
     * finishReason 缺失时回退占位值，保持 usage/终态链路兼容现有 chat 行为。
     */
    private String normalizeFinishReason(String finishReason) {
        return finishReason == null || finishReason.isBlank() ? "unknown" : finishReason;
    }

    /**
     * 统一收口 provider 错误码与错误文案，避免不同分支散落重复判空逻辑。
     */
    private String firstNonBlank(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second;
    }

    /**
     * 复用外层提供的附加事件映射，保证 `project.action.*` 仍由既有安全边界生成。
     */
    private List<ChatStreamEvent> mapSupplementalEvents(ChatReactExecutionContext context, LlmStreamEvent event) {
        return context.getSupplementalEventMapper() == null ? List.of() : context.getSupplementalEventMapper().apply(event);
    }

    /**
     * 后端已知的工具参数/语义失败直接自动回灌 observation，避免同一 run 卡在前端等待态。
     */
    private ToolCallFailureResult resolveAutoObservationFailure(ChatReactExecutionContext context, LlmStreamEvent event) {
        return context.getAutoObservationFailureExtractor() == null
                ? null
                : context.getAutoObservationFailureExtractor().apply(event);
    }

    /**
     * 自动 observation 仅复用现有结果结构，不扩展新的 DTO 协议。
     */
    private AgentObservationBatch toObservationBatch(int stepIndex, ToolCallFailureResult failure) {
        return AgentObservationBatch.builder()
                .stepIndex(stepIndex)
                .batchId("auto-" + UUID.randomUUID())
                .results(List.of(AgentObservationResult.builder()
                        .actionId(firstNonBlank(failure.getActionId(), failure.getToolCallId()))
                        .status("error")
                        .summary(firstNonBlank(failure.getMessage(), "Tool call validation failed"))
                        .toolName(failure.getToolName())
                        .errorCode(failure.getErrorCode())
                        .errorMessage(failure.getMessage())
                        .build()))
                .workspaceSummary(failure.getSafeArgumentsSummary())
                .build();
    }

    /**
     * run stop reason 统一经由外层记录器写回执行态，避免 react 子层直接依赖具体状态实现。
     */
    private void recordStopReason(ChatReactExecutionContext context, String stopReason) {
        if (context.getStopReasonRecorder() != null) {
            context.getStopReasonRecorder().accept(stopReason);
        }
    }

    /**
     * 当前 step 出错时直接收口为 FAILED，并继续沿用统一的 `agent.step.completed` 终态事件。
     */
    private Flux<ChatStreamEvent> emitStepFailure(ChatReactExecutionContext context, int stepIndex, Throwable error) {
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

    /**
     * 取消与运行时错误统一转换成稳定 stop reason，避免 FAILED step 再长出额外状态名。
     */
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

    /**
     * 每个规划段使用新的取消信号流，避免上一步的终止信号被下一个 step 复用污染。
     */
    private Flux<Long> cancellationSignal(ChatReactExecutionContext context) {
        return context.getCancellationSignalSupplier() == null
                ? Flux.never()
                : context.getCancellationSignalSupplier().get();
    }

    /**
     * step 规划期的局部累加器只记录本步文本与 tool batch，避免污染 run 级运行态。
     */
    @lombok.Getter
    private static class StepAccumulator {
        private final StringBuilder assistantDecisionBuilder = new StringBuilder();
        private final List<AgentToolCallSnapshot> toolBatch = new ArrayList<>();
        private AgentObservationBatch autoObservationBatch;

        /**
         * 逐段累积 assistant 文本，供 step 快照和持久化 assistant message 复用。
         */
        private void appendAssistantDecision(String delta) {
            if (delta != null) {
                assistantDecisionBuilder.append(delta);
            }
        }

        /**
         * 每个 tool call 只保留 actionId 与 toolName，避免把 arguments 原文写进 step-state。
         */
        private void addToolCall(String actionId, String toolName) {
            toolBatch.add(AgentToolCallSnapshot.builder()
                    .actionId(actionId)
                    .toolName(toolName)
                    .build());
        }

        /**
         * 同一步内只保留最近一次自动修正 observation，供 finalize 阶段决定直接续步。
         */
        private void recordAutoObservationFailure(AgentObservationBatch observationBatch) {
            this.autoObservationBatch = observationBatch;
        }

        /**
         * 对外暴露拼接后的 assistant 决策文本，避免 orchestrator 自己操作 StringBuilder。
         */
        private String getAssistantDecision() {
            return assistantDecisionBuilder.toString();
        }
    }
}
