package com.bolt.workbench.backend.modules.chat.application.react.state;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * observation 入站结果只暴露控制器真正需要的确认信息，避免泄漏运行态细节。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentObservationAcceptResult {

    private boolean duplicate;
    private String runId;
    private int stepIndex;
    private String batchId;
    private AgentStepStatus stepStatus;
    private AgentStopReason stopReason;
}
