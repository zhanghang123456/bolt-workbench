package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 记录单个 step 的最小事实快照，并强制只在四态之间流转。
 */
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class AgentStepState {

    private int stepIndex;
    private AgentStepStatus status;
    private String assistantDecision;
    @Builder.Default
    private List<AgentToolCallSnapshot> toolBatch = new ArrayList<>();
    private AgentObservationBatch observationBatch;
    private String observationFeedback;
    private AgentStopReason stopReason;
    private String failureCode;
    private String failureMessage;

    /**
     * step 创建时立即落到 CREATED，避免出现未初始化状态。
     */
    public static AgentStepState created(int stepIndex, String assistantDecision, List<AgentToolCallSnapshot> toolBatch) {
        return AgentStepState.builder()
                .stepIndex(stepIndex)
                .status(AgentStepStatus.CREATED)
                .assistantDecision(assistantDecision)
                .toolBatch(toolBatch == null ? List.of() : List.copyOf(toolBatch))
                .build();
    }

    /**
     * 进入等待 observation 时只切到 WAITING_FOR_OBSERVATION，不引入其他中间态。
     */
    public void markWaitingForObservation() {
        this.status = AgentStepStatus.WAITING_FOR_OBSERVATION;
    }

    /**
     * observation 收敛后直接完成 step，并同时保存裁剪后的模型回灌摘要。
     */
    public void markCompleted(AgentObservationBatch observationBatch, String observationFeedback, AgentStopReason stopReason) {
        this.status = AgentStepStatus.COMPLETED;
        this.observationBatch = observationBatch;
        this.observationFeedback = observationFeedback;
        this.stopReason = stopReason;
    }

    /**
     * 异常、取消和超时统一落到 FAILED，避免状态枚举继续扩散。
     */
    public void markFailed(AgentStopReason stopReason, String failureCode, String failureMessage) {
        this.status = AgentStepStatus.FAILED;
        this.stopReason = stopReason;
        this.failureCode = failureCode;
        this.failureMessage = failureMessage;
    }
}
