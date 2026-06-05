package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 记录单个 ChatRun 内的 ReAct 运行态，并为下一批任务提供稳定步进事实。
 */
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor
@AllArgsConstructor
public class AgentRunState {

    private String runId;
    private int maxSteps;
    private Integer currentStepIndex;
    private AgentStopReason stopReason;
    private boolean terminal;
    @Builder.Default
    private List<AgentStepState> steps = new ArrayList<>();

    /**
     * 新建 step 时更新当前索引，并把快照挂到 run 事实链上。
     */
    public void addStep(AgentStepState stepState) {
        if (stepState == null) {
            return;
        }
        this.currentStepIndex = stepState.getStepIndex();
        this.steps.add(stepState);
    }

    /**
     * run 终止时只写 stop reason 与 terminal 标记，不额外派生隐藏状态。
     */
    public void markTerminal(AgentStopReason stopReason) {
        this.terminal = true;
        this.stopReason = stopReason;
    }
}
