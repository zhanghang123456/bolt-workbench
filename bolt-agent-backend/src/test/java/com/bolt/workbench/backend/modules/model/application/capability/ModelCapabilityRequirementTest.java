package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelCapabilityRequirementTest {

    @Test
    void shouldBuildRequirementForRuntimeNeeds() {
        // requirement 需要能完整表达调用方对模型能力和上下文规模的最小要求。
        ModelCapabilityRequirement requirement = ModelCapabilityRequirement.builder()
                .requiresStreaming(true)
                .requiresToolCalling(true)
                .requiresStructuredOutput(true)
                .requiresVision(true)
                .requiresImageInput(true)
                .minContextWindow(128_000)
                .minOutputTokens(8_192)
                .taskType(ModelTaskType.CODING)
                .build();

        assertTrue(requirement.isRequiresStreaming());
        assertTrue(requirement.isRequiresToolCalling());
        assertTrue(requirement.isRequiresStructuredOutput());
        assertTrue(requirement.isRequiresVision());
        assertTrue(requirement.isRequiresImageInput());
        assertEquals(128_000, requirement.getMinContextWindow());
        assertEquals(8_192, requirement.getMinOutputTokens());
        assertEquals(ModelTaskType.CODING, requirement.getTaskType());
        assertTrue(requirement.requiresCapabilityCheck());
    }
}
