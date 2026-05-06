package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import java.util.Map;
import lombok.Builder;

/**
 * Prompt render 输出，包含内容、hash 与实际使用变量。
 */
@Builder
public record PromptRenderResult(
        PromptTemplate template,
        PromptTemplateVersion version,
        String renderedContent,
        String contentHash,
        String renderedContentHash,
        Map<String, Object> usedVariables,
        PromptResolutionResult resolution
) {
}
