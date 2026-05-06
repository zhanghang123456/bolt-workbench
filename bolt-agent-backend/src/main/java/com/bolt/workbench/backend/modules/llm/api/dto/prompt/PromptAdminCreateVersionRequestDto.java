package com.bolt.workbench.backend.modules.llm.api.dto.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.Map;

public record PromptAdminCreateVersionRequestDto(
        PromptTemplateType templateType,
        String versionName,
        String content,
        Map<String, Object> variableSchema,
        Map<String, Object> outputContract,
        String changeNote,
        String createdBy) {
}
