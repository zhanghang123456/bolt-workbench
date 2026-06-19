package com.bolt.workbench.backend.modules.chat.application.react.toolrpc;

public final class ToolRpcMethods {

    public static final String EXECUTOR_READY = "executor/ready";
    public static final String EXECUTOR_HEARTBEAT = "executor/heartbeat";
    public static final String TOOL_EXECUTE = "tool/execute";
    public static final String TOOL_PROGRESS = "tool/progress";
    public static final String TOOL_CANCEL = "tool/cancel";

    private ToolRpcMethods() {
    }
}
