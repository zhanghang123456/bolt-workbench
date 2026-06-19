package com.bolt.workbench.backend.modules.chat.application.react.state;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.PendingToolCommandRegistry;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolResultIngestStatus;
import com.bolt.workbench.backend.modules.chat.application.react.toolrpc.ToolRpcFinalCommand;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import java.util.List;
import java.util.Set;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;

/**
 * 在单个 `/api/chat` 运行期间维护 observation 等待点与 step 快照，避免主链路写成共享静态变量。
 */
@Getter
@Slf4j
public class AgentRunSession {

    private final AgentRunState runState;
    private Integer waitingStepIndex;
    private Sinks.One<AgentToolResultBatch> waitingToolResultSink;

    /**
     * 使用 runId 和 maxSteps 初始化运行状态。
     */
    public AgentRunSession(String runId, int maxSteps) {
        this.runState = AgentRunState.builder()
                .runId(runId)
                .maxSteps(maxSteps)
                .steps(new java.util.ArrayList<>())
                .build();
    }

    /**
     * 创建一个新的 step 并加入当前运行状态。
     */
    public synchronized AgentStepState createStep(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            java.util.Set<String> expectedToolCallIds,
            List<String> finalCommandIds,
            PendingToolCommandRegistry pendingToolCommandRegistry) {
        AgentStepState stepState = AgentStepState.created(
                stepIndex,
                assistantToolCallMessage,
                toolCalls,
                expectedToolCallIds,
                finalCommandIds,
                pendingToolCommandRegistry);
        runState.addStep(stepState);
        return stepState;
    }

    /**
     * 更新 step 的工具调用计划和最终命令信息。
     */
    public synchronized AgentStepState updateStepPlan(
            int stepIndex,
            ChatMessage assistantToolCallMessage,
            List<AgentToolCallSnapshot> toolCalls,
            java.util.Set<String> expectedToolCallIds,
            List<String> finalCommandIds,
            PendingToolCommandRegistry pendingToolCommandRegistry) {
        AgentStepState current = requireStep(stepIndex);
        AgentStepState updated = current.toBuilder()
                .assistantToolCallMessage(assistantToolCallMessage)
                .toolCalls(toolCalls == null ? List.of() : List.copyOf(toolCalls))
                .expectedToolCallIds(expectedToolCallIds == null ? Set.of() : Set.copyOf(expectedToolCallIds))
                .finalCommandIds(finalCommandIds == null ? List.of() : List.copyOf(finalCommandIds))
                .pendingToolCommandRegistry(pendingToolCommandRegistry)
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

    public synchronized ToolResultIngestResult acceptToolRpcFinalCommand(ToolRpcFinalCommand finalCommand) {
        if (finalCommand == null || finalCommand.getStepIndex() <= 0) {
            throw new InvalidRequestException("tool rpc final command is required");
        }
        AgentStepState stepState = requireStep(finalCommand.getStepIndex());
        PendingToolCommandRegistry pendingRegistry = stepState.getPendingToolCommandRegistry();
        if (pendingRegistry == null) {
            throw new InvalidRequestException("current step is not waiting for Tool RPC results");
        }
        if (waitingStepIndex == null || waitingToolResultSink == null || waitingStepIndex != finalCommand.getStepIndex()) {
            if (stepState.getToolResultBatch() != null) {
                return pendingRegistry.accept(finalCommand);
            }
            return ToolResultIngestResult.builder()
                    .status(ToolResultIngestStatus.LATE)
                    .commandId(finalCommand.getCommandId())
                    .runId(finalCommand.getRunId())
                    .stepIndex(finalCommand.getStepIndex())
                    .toolCallId(finalCommand.getToolCallId())
                    .toolName(finalCommand.getToolName())
                    .reason("step is no longer waiting for Tool RPC results")
                    .build();
        }
        if (runState.isTerminal()) {
            return ToolResultIngestResult.builder()
                    .status(ToolResultIngestStatus.LATE)
                    .commandId(finalCommand.getCommandId())
                    .runId(finalCommand.getRunId())
                    .stepIndex(finalCommand.getStepIndex())
                    .toolCallId(finalCommand.getToolCallId())
                    .toolName(finalCommand.getToolName())
                    .reason("chat run is already terminal")
                    .build();
        }
        ToolResultIngestResult ingestResult = pendingRegistry.accept(finalCommand);
        if (ingestResult.getStatus() == ToolResultIngestStatus.COMPLETED && ingestResult.getCompletedBatch() != null) {
            stepState.markCompleted(ingestResult.getCompletedBatch(), null);
            waitingStepIndex = null;
            Sinks.One<AgentToolResultBatch> sink = waitingToolResultSink;
            waitingToolResultSink = null;
            Sinks.EmitResult emitResult = sink.tryEmitValue(ingestResult.getCompletedBatch());
            if (emitResult.isFailure()) {
                throw new InvalidRequestException("tool result batch has already been consumed");
            }
        }
        return ingestResult;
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

    public synchronized void clearWaitingToolResults(int stepIndex) {
        if (waitingStepIndex == null || waitingToolResultSink == null) {
            return;
        }
        if (waitingStepIndex != stepIndex) {
            return;
        }
        waitingStepIndex = null;
        waitingToolResultSink = null;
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
     * 统一校验 stepIndex 对应的快照是否存在，避免不同调用点抛不同错误文案。
     */
    private AgentStepState requireStep(int stepIndex) {
        if (stepIndex <= 0 || runState.getSteps().size() < stepIndex) {
            throw new InvalidRequestException("stepIndex does not exist in current chat run");
        }
        return runState.getSteps().get(stepIndex - 1);
    }
}
