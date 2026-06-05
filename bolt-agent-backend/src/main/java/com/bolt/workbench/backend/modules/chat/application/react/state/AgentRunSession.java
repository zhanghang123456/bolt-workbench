package com.bolt.workbench.backend.modules.chat.application.react.state;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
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
    private final Set<String> acceptedObservationKeys = new HashSet<>();
    private Integer waitingStepIndex;
    private Sinks.One<AgentObservationBatch> waitingObservationSink;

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
     * 创建新 step 时立即挂到 runState，确保后续 observation 能按 stepIndex 精确定位。
     */
    public synchronized AgentStepState createStep(int stepIndex, String assistantDecision, List<AgentToolCallSnapshot> toolBatch) {
        AgentStepState stepState = AgentStepState.created(stepIndex, assistantDecision, toolBatch);
        runState.addStep(stepState);
        return stepState;
    }

    /**
     * 规划阶段结束后回填 assistant decision 与 tool batch，避免等待 observation 前丢失 step 快照。
     */
    public synchronized AgentStepState updateStepPlan(int stepIndex, String assistantDecision, List<AgentToolCallSnapshot> toolBatch) {
        AgentStepState current = requireStep(stepIndex);
        AgentStepState updated = current.toBuilder()
                .assistantDecision(assistantDecision)
                .toolBatch(toolBatch == null ? List.of() : List.copyOf(toolBatch))
                .build();
        runState.getSteps().set(stepIndex - 1, updated);
        return updated;
    }

    /**
     * 当前 step 进入等待 observation 后，开放一次性的 sink 供 POST 接口交付结果。
     */
    public synchronized Mono<AgentObservationBatch> waitForObservation(int stepIndex) {
        AgentStepState stepState = requireStep(stepIndex);
        stepState.markWaitingForObservation();
        waitingStepIndex = stepIndex;
        waitingObservationSink = Sinks.one();
        return waitingObservationSink.asMono();
    }

    /**
     * observation 只允许命中当前等待中的 step，并按 runId+stepIndex+batchId 做幂等。
     */
    public synchronized AgentObservationAcceptResult acceptObservation(
            AgentObservationBatch observationBatch,
            String observationFeedback) {
        if (observationBatch == null) {
            throw new InvalidRequestException("observationBatch is required");
        }
        int stepIndex = observationBatch.getStepIndex();
        AgentStepState stepState = requireStep(stepIndex);
        String observationKey = stepKey(stepIndex, observationBatch.getBatchId());
        if (acceptedObservationKeys.contains(observationKey)) {
            return AgentObservationAcceptResult.builder()
                    .duplicate(true)
                    .runId(runState.getRunId())
                    .stepIndex(stepIndex)
                    .batchId(observationBatch.getBatchId())
                    .stepStatus(stepState.getStatus())
                    .stopReason(stepState.getStopReason())
                    .build();
        }
        if (runState.isTerminal()) {
            throw new InvalidRequestException("chat run is already terminal");
        }
        if (waitingStepIndex == null || waitingObservationSink == null || waitingStepIndex != stepIndex) {
            throw new InvalidRequestException("observation step does not match current waiting step");
        }
        acceptedObservationKeys.add(observationKey);
        stepState.markCompleted(observationBatch, observationFeedback, null);
        waitingStepIndex = null;
        Sinks.One<AgentObservationBatch> sink = waitingObservationSink;
        waitingObservationSink = null;
        Sinks.EmitResult emitResult = sink.tryEmitValue(observationBatch);
        if (emitResult.isFailure()) {
            throw new InvalidRequestException("observation batch has already been consumed");
        }
        return AgentObservationAcceptResult.builder()
                .duplicate(false)
                .runId(runState.getRunId())
                .stepIndex(stepIndex)
                .batchId(observationBatch.getBatchId())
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
        if (waitingObservationSink != null) {
            waitingObservationSink.tryEmitError(new InvalidRequestException(failureMessage));
            waitingObservationSink = null;
            waitingStepIndex = null;
        }
    }

    /**
     * 当前 step 完成后可补写 stop reason，供 assistant_final / max_steps_reached 终态复用。
     */
    public synchronized void completeStep(int stepIndex, AgentStopReason stopReason) {
        AgentStepState stepState = requireStep(stepIndex);
        if (stepState.getStatus() != AgentStepStatus.COMPLETED) {
            stepState.markCompleted(stepState.getObservationBatch(), stepState.getObservationFeedback(), stopReason);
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
    private String stepKey(int stepIndex, String batchId) {
        return runState.getRunId() + ":" + stepIndex + ":" + batchId;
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
