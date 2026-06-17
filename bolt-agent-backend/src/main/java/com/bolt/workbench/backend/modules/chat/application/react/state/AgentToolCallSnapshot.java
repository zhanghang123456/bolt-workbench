package com.bolt.workbench.backend.modules.chat.application.react.state;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 记录单个 tool call 的最小快照，供 step-state 与 tool-results 对齐 toolCallId。
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AgentToolCallSnapshot {

    private String toolCallId;
    private String toolName;
    private String commandId;
}
