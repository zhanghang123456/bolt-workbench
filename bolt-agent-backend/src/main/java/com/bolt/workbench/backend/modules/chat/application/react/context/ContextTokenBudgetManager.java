package com.bolt.workbench.backend.modules.chat.application.react.context;

import com.bolt.workbench.backend.modules.chat.application.react.LlmToolHistoryCompactor;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class ContextTokenBudgetManager {

    private final ContextTokenEstimator contextTokenEstimator;
    private final LlmToolHistoryCompactor llmToolHistoryCompactor;

    @Value("${bolt.chat.react.context.max-model-context-tokens:1000000}")
    private long maxModelContextTokens = 1_000_000L;

    @Value("${bolt.chat.react.context.compaction-trigger-tokens:256000}")
    private long compactionTriggerTokens = 256_000L;

    @Value("${bolt.chat.react.context.compaction-trigger-ratio:0.75}")
    private double compactionTriggerRatio = 0.75d;

    @Value("${bolt.chat.react.context.keep-recent-tool-steps:3}")
    private int keepRecentToolSteps = 3;

    @Value("${bolt.chat.react.context.recent-tool-args-max-bytes:131072}")
    private int recentToolArgsMaxBytes = 131_072;

    public ContextBudgetResult preparePrompt(LlmPrompt prompt) {
        long estimatedTokens = contextTokenEstimator == null ? 0L : contextTokenEstimator.estimate(prompt);
        long ratioTriggerTokens = Math.max(1L, Math.round(maxModelContextTokens * compactionTriggerRatio));
        long effectiveTriggerTokens = Math.min(compactionTriggerTokens, ratioTriggerTokens);
        boolean triggered = estimatedTokens >= effectiveTriggerTokens;
        ContextBudgetDecision decision = new ContextBudgetDecision(
                estimatedTokens,
                effectiveTriggerTokens,
                triggered,
                keepRecentToolSteps,
                recentToolArgsMaxBytes);
        int messageCount = prompt == null || prompt.getMessages() == null ? 0 : prompt.getMessages().size();
        log.info(
                "context.budget.checked estimatedTokens={} triggerTokens={} triggered={} messageCount={}",
                estimatedTokens,
                effectiveTriggerTokens,
                triggered,
                messageCount);
        if (!triggered || prompt == null) {
            log.info(
                    "context.compaction.skipped estimatedTokens={} triggerTokens={}",
                    estimatedTokens,
                    effectiveTriggerTokens);
            return new ContextBudgetResult(prompt, decision);
        }
        log.info(
                "context.compaction.triggered estimatedTokens={} triggerTokens={} keepRecentToolSteps={} recentToolArgsMaxBytes={}",
                estimatedTokens,
                effectiveTriggerTokens,
                keepRecentToolSteps,
                recentToolArgsMaxBytes);
        ToolHistoryCompactionOptions options = new ToolHistoryCompactionOptions(keepRecentToolSteps, recentToolArgsMaxBytes);
        return new ContextBudgetResult(llmToolHistoryCompactor.compact(prompt, options), decision);
    }
}
