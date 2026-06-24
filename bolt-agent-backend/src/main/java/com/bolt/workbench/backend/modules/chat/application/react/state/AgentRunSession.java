package com.bolt.workbench.backend.modules.chat.application.react.state;

import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;

/**
 * 在单个 `/api/chat` 运行期间维护 observation 等待点与 step 快照，避免主链路写成共享静态变量。
 */
@Getter
@Slf4j
public class AgentRunSession {

    private final AgentRunState runState;

    public AgentRunSession(String runId, int maxSteps) {
        this.runState = AgentRunState.builder()
                .runId(runId)
                .maxSteps(maxSteps)
                .steps(new java.util.ArrayList<>())
                .build();
    }

    public synchronized AgentStepState createStep(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            java.util.Set<String> expectedToolCallIds,
            List<String> finalCommandIds) {
        AgentStepState stepState = AgentStepState.created(
                stepIndex,
                assistantToolCallMessage,
                toolCalls,
                expectedToolCallIds,
                finalCommandIds);
        runState.addStep(stepState);
        return stepState;
    }

    public synchronized AgentStepState updateStepPlan(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            java.util.Set<String> expectedToolCallIds,
            List<String> finalCommandIds) {
        AgentStepState current = requireStep(stepIndex);
        AgentStepState updated = current.toBuilder()
                .assistantToolCallMessage(assistantToolCallMessage)
                .toolCalls(toolCalls == null ? List.of() : List.copyOf(toolCalls))
                .expectedToolCallIds(expectedToolCallIds == null ? Set.of() : Set.copyOf(expectedToolCallIds))
                .finalCommandIds(finalCommandIds == null ? List.of() : List.copyOf(finalCommandIds))
                .build();
        runState.getSteps().set(stepIndex - 1, updated);
        return updated;
    }

    public synchronized void markWaitingForToolResults(int stepIndex) {
        requireStep(stepIndex).markWaitingForObservation();
    }

    public synchronized void completeToolResults(int stepIndex, AgentToolResultBatch toolResultBatch) {
        requireStep(stepIndex).markCompleted(toolResultBatch, null);
    }

    public synchronized void completeRun(AgentStopReason stopReason) {
        runState.markTerminal(stopReason);
    }

    public synchronized void failRun(int stepIndex, AgentStopReason stopReason, String failureCode, String failureMessage) {
        AgentStepState stepState = requireStep(stepIndex);
        stepState.markFailed(stopReason, failureCode, failureMessage);
        runState.markTerminal(stopReason);
    }

    public synchronized void completeStep(int stepIndex, AgentStopReason stopReason) {
        AgentStepState stepState = requireStep(stepIndex);
        if (stepState.getStatus() != AgentStepStatus.COMPLETED) {
            stepState.markCompleted(stepState.getToolResultBatch(), stopReason);
        } else {
            stepState = stepState.toBuilder().stopReason(stopReason).build();
            runState.getSteps().set(stepIndex - 1, stepState);
        }
    }

    public synchronized AgentStepState getStep(int stepIndex) {
        return requireStep(stepIndex);
    }

    private AgentStepState requireStep(int stepIndex) {
        if (stepIndex <= 0 || runState.getSteps().size() < stepIndex) {
            throw new IllegalArgumentException("stepIndex does not exist in current chat run");
        }
        return runState.getSteps().get(stepIndex - 1);
    }
}
