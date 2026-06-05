package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 收口一次批量 observation 上报，避免主链路直接依赖 Web DTO。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentObservationBatch {

    private int stepIndex;
    private String batchId;
    private List<AgentObservationResult> results;
    private Map<String, Object> workspaceSummary;
    private Map<String, Object> previewState;
    private String clientTimestamp;
}
