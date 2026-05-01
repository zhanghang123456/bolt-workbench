package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 聚合 Context 阶段 summary 与 file selection 的 usage，供后续 Chat 模块统一累计。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ContextUsage {

    private LlmUsage summaryUsage;
    private LlmUsage fileSelectionUsage;
    private LlmUsage totalUsage;

    /**
     * 对两个子阶段 usage 做空值安全聚合，避免调用方重复写 token 累加逻辑。
     */
    public static ContextUsage of(LlmUsage summaryUsage, LlmUsage fileSelectionUsage) {
        return ContextUsage.builder()
                .summaryUsage(summaryUsage)
                .fileSelectionUsage(fileSelectionUsage)
                .totalUsage(sum(summaryUsage, fileSelectionUsage))
                .build();
    }

    private static LlmUsage sum(LlmUsage left, LlmUsage right) {
        if (left == null && right == null) {
            return null;
        }
        return new LlmUsage(
                sumValue(left == null ? null : left.getInputTokens(), right == null ? null : right.getInputTokens()),
                sumValue(left == null ? null : left.getOutputTokens(), right == null ? null : right.getOutputTokens()),
                sumValue(left == null ? null : left.getTotalTokens(), right == null ? null : right.getTotalTokens()));
    }

    private static Integer sumValue(Integer left, Integer right) {
        if (left == null && right == null) {
            return null;
        }
        return (left == null ? 0 : left) + (right == null ? 0 : right);
    }
}
