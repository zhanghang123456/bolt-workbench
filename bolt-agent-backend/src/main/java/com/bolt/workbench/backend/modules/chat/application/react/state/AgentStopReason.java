package com.bolt.workbench.backend.modules.chat.application.react.state;

/**
 * 收敛 run/step 停止原因，避免 controller 或前端自己推断终止语义。
 */
public enum AgentStopReason {

    ASSISTANT_FINAL("assistant_final"),
    MAX_STEPS_REACHED("max_steps_reached"),
    TOOL_FAILED("tool_failed"),
    OBSERVATION_TIMEOUT("observation_timeout"),
    USER_CANCELLED("user_cancelled"),
    RUNTIME_ERROR("runtime_error");

    private final String code;

    /**
     * 为 SSE 和运行态暴露稳定 code，不额外引入第二套字符串常量。
     */
    AgentStopReason(String code) {
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
