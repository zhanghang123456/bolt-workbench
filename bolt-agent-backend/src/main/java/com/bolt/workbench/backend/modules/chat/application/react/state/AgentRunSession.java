package com.bolt.workbench.backend.modules.chat.application.react.state;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * 在单个 `/api/chat` 运行期间维护 observation 等待点与 step 快照，避免主链路写成共享静态变量。
 */
@Getter
public class AgentRunSession {

    private final AgentRunState runState;
    private final Set<String> acceptedToolResultKeys = new HashSet<>();
    private Integer waitingStepIndex;
    private Sinks.One<AgentToolResultBatch> waitingToolResultSink;

    /**
     * session 初始化时固定 runId 与 maxSteps，为后续步进校验提供唯一上下文。
     */
    public AgentRunSession(String runId, int maxSteps) {
        this.runState = AgentRunState.builder()
                .runId(runId)
                .maxSteps(maxSteps)
                .steps(new java.util.ArrayList<>())
                .build();
    }

    /**
     * 创建新 step 时立即挂到 runState，确保后续 tool results 能按 stepIndex 精确定位。
     */
    public synchronized AgentStepState createStep(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            Set<String> expectedToolCallIds,
            String submissionId) {
        AgentStepState stepState = AgentStepState.created(
                stepIndex,
                assistantToolCallMessage,
                toolCalls,
                expectedToolCallIds,
                submissionId);
        runState.addStep(stepState);
        return stepState;
    }

    /**
     * 规划阶段结束后回填 assistant tool-call message / tool ids / submissionId，避免等待 tool results 前丢失 step 快照。
     */
    public synchronized AgentStepState updateStepPlan(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            Set<String> expectedToolCallIds,
            String submissionId) {
        AgentStepState current = requireStep(stepIndex);
        AgentStepState updated = current.toBuilder()
                .assistantToolCallMessage(assistantToolCallMessage)
                .toolCalls(toolCalls == null ? List.of() : List.copyOf(toolCalls))
                .expectedToolCallIds(expectedToolCallIds == null ? Set.of() : Set.copyOf(expectedToolCallIds))
                .submissionId(submissionId)
                .build();
        runState.getSteps().set(stepIndex - 1, updated);
        return updated;
    }

    /**
     * 当前 step 进入等待 tool results 后，开放一次性的 sink 供 POST 接口交付结果。
     */
    public synchronized Mono<AgentToolResultBatch> waitForToolResults(int stepIndex) {
        AgentStepState stepState = requireStep(stepIndex);
        stepState.markWaitingForObservation();
        waitingStepIndex = stepIndex;
        waitingToolResultSink = Sinks.one();
        return waitingToolResultSink.asMono();
    }

    /**
     * tool results 只允许命中当前等待中的 step，并按 runId+stepIndex+submissionId 做幂等。
     */
    public synchronized AgentToolResultAcceptResult acceptToolResults(AgentToolResultBatch toolResultBatch) {
        if (toolResultBatch == null) {
            throw new InvalidRequestException("toolResultBatch is required");
        }
        int stepIndex = toolResultBatch.getStepIndex();
        AgentStepState stepState = requireStep(stepIndex);
        String toolResultKey = stepKey(stepIndex, toolResultBatch.getSubmissionId());
        if (acceptedToolResultKeys.contains(toolResultKey)) {
            return AgentToolResultAcceptResult.builder()
                    .duplicate(true)
                    .runId(runState.getRunId())
                    .stepIndex(stepIndex)
                    .submissionId(toolResultBatch.getSubmissionId())
                    .stepStatus(stepState.getStatus())
                    .stopReason(stepState.getStopReason())
                    .build();
        }
        if (runState.isTerminal()) {
            throw new InvalidRequestException("chat run is already terminal");
        }
        if (waitingStepIndex == null || waitingToolResultSink == null || waitingStepIndex != stepIndex) {
            throw new InvalidRequestException("tool results step does not match current waiting step");
        }
        validateToolResultBatch(stepState, toolResultBatch);
        acceptedToolResultKeys.add(toolResultKey);
        stepState.markCompleted(toolResultBatch, null);
        waitingStepIndex = null;
        Sinks.One<AgentToolResultBatch> sink = waitingToolResultSink;
        waitingToolResultSink = null;
        Sinks.EmitResult emitResult = sink.tryEmitValue(toolResultBatch);
        if (emitResult.isFailure()) {
            throw new InvalidRequestException("tool result batch has already been consumed");
        }
        return AgentToolResultAcceptResult.builder()
                .duplicate(false)
                .runId(runState.getRunId())
                .stepIndex(stepIndex)
                .submissionId(toolResultBatch.getSubmissionId())
                .stepStatus(stepState.getStatus())
                .stopReason(stepState.getStopReason())
                .build();
    }

    /**
     * 成功收口时统一记录 run stop reason，避免下游再从 finishReason 反推业务终态。
     */
    public synchronized void completeRun(AgentStopReason stopReason) {
        runState.markTerminal(stopReason);
    }

    /**
     * 失败收口会把当前 step 一并打到 FAILED，保持四态事实与运行终态一致。
     */
    public synchronized void failRun(int stepIndex, AgentStopReason stopReason, String failureCode, String failureMessage) {
        AgentStepState stepState = requireStep(stepIndex);
        stepState.markFailed(stopReason, failureCode, failureMessage);
        runState.markTerminal(stopReason);
        if (waitingToolResultSink != null) {
            waitingToolResultSink.tryEmitError(new InvalidRequestException(failureMessage));
            waitingToolResultSink = null;
            waitingStepIndex = null;
        }
    }

    /**
     * 当前 step 完成后可补写 stop reason，供 assistant_final / max_steps_reached 终态复用。
     */
    public synchronized void completeStep(int stepIndex, AgentStopReason stopReason) {
        AgentStepState stepState = requireStep(stepIndex);
        if (stepState.getStatus() != AgentStepStatus.COMPLETED) {
            stepState.markCompleted(stepState.getToolResultBatch(), stopReason);
        } else {
            stepState = stepState.toBuilder().stopReason(stopReason).build();
            runState.getSteps().set(stepIndex - 1, stepState);
        }
    }

    /**
     * 查询 step 快照时只允许按已创建索引读取，避免 observation 命中未知 step。
     */
    public synchronized AgentStepState getStep(int stepIndex) {
        return requireStep(stepIndex);
    }

    /**
     * 以固定 key 生成幂等标识，避免在多个入口重复拼接规则。
     */
    private String stepKey(int stepIndex, String submissionId) {
        return runState.getRunId() + ":" + stepIndex + ":" + submissionId;
    }

    private void validateToolResultBatch(AgentStepState stepState, AgentToolResultBatch toolResultBatch) {
        if (stepState == null || toolResultBatch == null) {
            return;
        }
        if (stepState.getSubmissionId() != null && !stepState.getSubmissionId().equals(toolResultBatch.getSubmissionId())) {
            throw new InvalidRequestException("submissionId does not match current waiting step");
        }
        Set<String> expectedToolCallIds = stepState.getExpectedToolCallIds();
        if (expectedToolCallIds == null || expectedToolCallIds.isEmpty()) {
            return;
        }
        Set<String> submittedToolCallIds = new HashSet<>();
        if (toolResultBatch.getToolResults() != null) {
            for (AgentToolResultItem item : toolResultBatch.getToolResults()) {
                if (item != null && item.getToolCallId() != null && !item.getToolCallId().isBlank()) {
                    submittedToolCallIds.add(item.getToolCallId());
                }
            }
        }
        if (!submittedToolCallIds.equals(expectedToolCallIds)) {
            throw new InvalidRequestException("toolCallIds do not match current waiting step");
        }
    }

    /**
     * 统一校验 stepIndex 对应的快照是否存在，避免不同调用点抛不同错误文案。
     */
    private AgentStepState requireStep(int stepIndex) {
        if (stepIndex <= 0 || runState.getSteps().size() < stepIndex) {
            throw new InvalidRequestException("stepIndex does not exist in current chat run");
        }
        return runState.getSteps().get(stepIndex - 1);
    }
}
