package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达 Context 阶段 summary 子流程的最小输出，只返回文本与 usage，不提前写 annotation。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatSummaryResult {

    private String summary;
    private LlmUsage usage;
    private String promptTemplateId;
    private String promptTemplateVersion;
    private boolean skipped;
}
