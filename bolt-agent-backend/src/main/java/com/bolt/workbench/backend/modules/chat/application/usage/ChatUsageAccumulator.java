package com.bolt.workbench.backend.modules.chat.application.usage;

import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;

/**
 * 合并 Chat 链路产生的 usage。
 */
public interface ChatUsageAccumulator {

    /**
     * 合并已有 usage 与新增 usage。
     */
    LlmUsage accumulate(LlmUsage currentUsage, LlmUsage nextUsage);
}
