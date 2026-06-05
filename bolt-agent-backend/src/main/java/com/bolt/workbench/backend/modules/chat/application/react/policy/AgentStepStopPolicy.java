package com.bolt.workbench.backend.modules.chat.application.react.policy;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentRunState;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStopReason;
import org.springframework.stereotype.Component;

/**
 * 集中判定 ReAct step/run 的停止条件，避免 controller 和 orchestrator 各自推断终态。
 */
@Component
public class AgentStepStopPolicy {

    /**
     * 无 tool batch 时按 assistant final 收口，保持 `/api/chat` 可以直接给出最终答复。
     */
    public AgentStopReason assistantFinalReason(boolean hasToolCalls) {
        return hasToolCalls ? null : AgentStopReason.ASSISTANT_FINAL;
    }

    /**
     * 当前 run 还要继续下一步时检查 maxSteps 与 observation 中的失败结果。
     */
    public AgentStopReason afterObservation(AgentRunState runState, AgentObservationBatch observationBatch) {
        if (runState != null && runState.getCurrentStepIndex() != null && runState.getCurrentStepIndex() >= runState.getMaxSteps()) {
            return hasFailure(observationBatch) ? AgentStopReason.TOOL_FAILED : AgentStopReason.MAX_STEPS_REACHED;
        }
        return null;
    }

    /**
     * observation 结果中出现 error/timeout/cancelled 时视为工具失败事实，供上限场景收口。
     */
    private boolean hasFailure(AgentObservationBatch observationBatch) {
        if (observationBatch == null || observationBatch.getResults() == null) {
            return false;
        }
        for (AgentObservationResult result : observationBatch.getResults()) {
            String status = result == null ? null : result.getStatus();
            if (status != null
                    && !"success".equalsIgnoreCase(status)
                    && !"ok".equalsIgnoreCase(status)) {
                return true;
            }
        }
        return false;
    }
}
