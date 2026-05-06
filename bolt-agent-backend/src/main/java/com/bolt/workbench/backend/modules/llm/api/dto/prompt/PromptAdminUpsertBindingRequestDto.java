package com.bolt.workbench.backend.modules.llm.api.dto.prompt;

public record PromptAdminUpsertBindingRequestDto(
        String bindingId,
        String versionId,
        String chatMode,
        String providerPattern,
        String modelPattern,
        String locale,
        String environment,
        String featureFlag,
        Integer priority,
        Integer rolloutPercentage) {
}
