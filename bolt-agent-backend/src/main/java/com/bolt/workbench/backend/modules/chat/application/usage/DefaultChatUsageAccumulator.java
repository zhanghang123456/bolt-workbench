package com.bolt.workbench.backend.modules.chat.application.usage;

import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import org.springframework.stereotype.Component;

/**
 * 统一累加 chat 链路各阶段 usage，避免不同服务各自手写 token 求和。
 */
@Component
public class DefaultChatUsageAccumulator implements ChatUsageAccumulator {

    /**
     * 对已有 usage 与新增 usage 做空值安全聚合，后续阶段可在此基础上继续扩展来源。
     */
    @Override
    public LlmUsage accumulate(LlmUsage currentUsage, LlmUsage nextUsage) {
        if (currentUsage == null && nextUsage == null) {
            return null;
        }
        return new LlmUsage(
                sum(currentUsage == null ? null : currentUsage.getInputTokens(), nextUsage == null ? null : nextUsage.getInputTokens()),
                sum(currentUsage == null ? null : currentUsage.getOutputTokens(), nextUsage == null ? null : nextUsage.getOutputTokens()),
                sum(currentUsage == null ? null : currentUsage.getTotalTokens(), nextUsage == null ? null : nextUsage.getTotalTokens()));
    }

    private Integer sum(Integer left, Integer right) {
        if (left == null && right == null) {
            return null;
        }
        return (left == null ? 0 : left) + (right == null ? 0 : right);
    }
}
