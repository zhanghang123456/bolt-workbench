package com.bolt.workbench.backend.modules.chat.application.react.context;

public record ContextBudgetDecision(
        long estimatedTokens,
        long effectiveTriggerTokens,
        boolean compactionTriggered,
        int keepRecentToolSteps,
        int recentToolArgsMaxBytes) {}
