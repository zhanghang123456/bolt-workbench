package com.bolt.workbench.backend.modules.chat.application.usage;

import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;

/**
 * 预留 usage 聚合边界，供 context、response、continuation 阶段统一累计。
 */
public interface ChatUsageAccumulator {

    /**
     * 合并已有 usage 与新增 usage，具体累加规则由后续任务实现。
     */
    LlmUsage accumulate(LlmUsage currentUsage, LlmUsage nextUsage);
}
