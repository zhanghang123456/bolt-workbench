package com.bolt.workbench.backend.modules.chat.application.react.state;

import java.util.List;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 收敛单个 step 的最终 tool result batch，供下一轮 LLM 续步直接消费。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolResultBatch {

    private int stepIndex;
    @Builder.Default
    private List<String> expectedToolCallIds = List.of();
    @Builder.Default
    private List<String> finalCommandIds = List.of();
    @Builder.Default
    private List<AgentToolResultItem> toolResults = List.of();
    private Map<String, Object> workspaceSnapshot;
    private Map<String, Object> previewState;
    private String clientTimestamp;
}
