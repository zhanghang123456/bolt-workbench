package com.bolt.workbench.backend.modules.chat.application.react.state;

import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.PendingToolCommandRegistry;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
    private ChatMessage assistantToolCallMessage;
    @Builder.Default
    private List<AgentToolCallSnapshot> toolCalls = new ArrayList<>();
    @Builder.Default
    private Set<String> expectedToolCallIds = Set.of();
    @Builder.Default
    private List<String> finalCommandIds = List.of();
    private AgentToolResultBatch toolResultBatch;
    private AgentStopReason stopReason;
    private String failureCode;
    private String failureMessage;
    private PendingToolCommandRegistry pendingToolCommandRegistry;

    /**
     * step 创建时立即落到 CREATED，避免出现未初始化状态。
     */
    public static AgentStepState created(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            Set<String> expectedToolCallIds,
            List<String> finalCommandIds,
            PendingToolCommandRegistry pendingToolCommandRegistry) {
        return AgentStepState.builder()
                .stepIndex(stepIndex)
                .status(AgentStepStatus.CREATED)
                .assistantToolCallMessage(assistantToolCallMessage)
                .toolCalls(toolCalls == null ? List.of() : List.copyOf(toolCalls))
                .expectedToolCallIds(expectedToolCallIds == null ? Set.of() : Set.copyOf(expectedToolCallIds))
                .finalCommandIds(finalCommandIds == null ? List.of() : List.copyOf(finalCommandIds))
                .pendingToolCommandRegistry(pendingToolCommandRegistry)
                .build();
    }

    /**
     * 进入等待 observation 时只切到 WAITING_FOR_OBSERVATION，不引入其他中间态。
     */
    public void markWaitingForObservation() {
        this.status = AgentStepStatus.WAITING_FOR_OBSERVATION;
    }

    /**
     * tool results 收敛后直接完成 step，并保存本步结构化结果。
     */
    public void markCompleted(AgentToolResultBatch toolResultBatch, AgentStopReason stopReason) {
        this.status = AgentStepStatus.COMPLETED;
        this.toolResultBatch = toolResultBatch;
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
