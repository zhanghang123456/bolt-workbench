package com.bolt.workbench.backend.modules.chat.application.react.state;

/**
 * ReAct step 只允许使用四态，作为后端与 SSE 的唯一状态事实来源。
 */
public enum AgentStepStatus {

    CREATED,
    WAITING_FOR_OBSERVATION,
    COMPLETED,
    FAILED
}
