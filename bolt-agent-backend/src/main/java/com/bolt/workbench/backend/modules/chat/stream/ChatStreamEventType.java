package com.bolt.workbench.backend.modules.chat.stream;

import java.util.Arrays;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * typed SSE v2 前端可见事件枚举，wireName 与契约索引 C-V2-Event 保持一致。
 */
@Getter
@RequiredArgsConstructor
public enum ChatStreamEventType {

    RUN_STARTED("run.started"),
    RUN_COMPLETED("run.completed"),
    RUN_FAILED("run.failed"),
    AGENT_STEP_STARTED("agent.step.started"),
    AGENT_STEP_WAITING_OBSERVATION("agent.step.waiting_observation"),
    AGENT_STEP_OBSERVED("agent.step.observed"),
    AGENT_STEP_COMPLETED("agent.step.completed"),
    MESSAGE_DELTA("message.delta"),
    MESSAGE_COMPLETED("message.completed"),
    TOOL_CALL_STARTED("tool.call.started"),
    TOOL_CALL_DELTA("tool.call.delta"),
    TOOL_CALL_COMPLETED("tool.call.completed"),
    PROJECT_ACTION_ARTIFACT_OPENED("project.action.artifact.opened"),
    PROJECT_ACTION_FILE_OPENED("project.action.file.opened"),
    PROJECT_ACTION_FILE_DELTA("project.action.file.delta"),
    PROJECT_ACTION_FILE_CLOSED("project.action.file.closed"),
    PROJECT_ACTION_COMMAND_REQUESTED("project.action.command.requested"),
    PROJECT_ACTION_ACTION_ERROR("project.action.action.error"),
    REASONING_DELTA("reasoning.delta");

    private final String wireName;

    /**
     * 将 wire event 名称收敛回枚举，供后续 parser / contract test 复用同一事实来源。
     */
    public static ChatStreamEventType fromWireName(String wireName) {
        return Arrays.stream(values())
                .filter(type -> type.wireName.equals(wireName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unsupported chat stream event type: " + wireName));
    }
}
