package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptResolutionSource;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateVersion;
import lombok.Builder;

/**
 * Prompt resolution 输出，明确携带来源，供后续 render/snapshot 记录。
 */
@Builder
public record PromptResolutionResult(
        PromptTemplate template,
        PromptTemplateVersion version,
        PromptBinding binding,
        PromptResolutionSource source
) {
}
