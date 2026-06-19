package com.bolt.workbench.backend.modules.chat.application.react.context;

public record ToolHistoryCompactionOptions(int keepRecentToolSteps, int recentToolArgsMaxBytes) {

    public ToolHistoryCompactionOptions {
        keepRecentToolSteps = Math.max(1, keepRecentToolSteps);
        recentToolArgsMaxBytes = Math.max(1, recentToolArgsMaxBytes);
    }
}
