package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 收口一次批量 tool result 上报，避免主链路直接依赖 Web DTO。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolResultBatch {

    private int stepIndex;
    private String submissionId;
    private List<AgentToolResultItem> toolResults;
    private Map<String, Object> workspaceSnapshot;
    private Map<String, Object> previewState;
    private String clientTimestamp;
}
