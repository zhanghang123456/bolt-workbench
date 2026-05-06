package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.Set;
import lombok.Builder;

/**
 * Prompt resolution 输入命令，维度与 2.4 兼容契约索引保持一致。
 */
@Builder
public record PromptResolutionCommand(
        PromptTemplateId templateId,
        PromptTemplateType templateType,
        String chatMode,
        String provider,
        String model,
        String locale,
        String environment,
        Set<String> featureFlags,
        String runId,
        String conversationId
) {

    public Set<String> featureFlags() {
        return featureFlags == null ? Set.of() : Set.copyOf(featureFlags);
    }
}
