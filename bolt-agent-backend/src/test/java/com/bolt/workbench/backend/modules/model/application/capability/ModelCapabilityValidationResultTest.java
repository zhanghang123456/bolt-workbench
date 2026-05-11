package com.bolt.workbench.backend.modules.model.application.capability;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelCapabilityValidationResultTest {

    @Test
    void shouldRepresentWarningAndViolationTogether() {
        // 校验结果需要同时携带 warning 和 violation，避免一律退化为异常。
        ModelCapabilityValidationResult result = ModelCapabilityValidationResult.builder()
                .warning(ModelCapabilityWarning.builder()
                        .code("model.capability.unknown")
                        .fieldName("streaming")
                        .message("streaming 未声明")
                        .requiredValue("SUPPORTED")
                        .actualValue("UNKNOWN")
                        .build())
                .violation(ModelCapabilityViolation.builder()
                        .code("model.capability.unsupported")
                        .fieldName("toolCalling")
                        .message("toolCalling 不支持")
                        .requiredValue("SUPPORTED")
                        .actualValue("UNSUPPORTED")
                        .build())
                .build();

        assertTrue(result.hasWarnings());
        assertTrue(result.hasViolations());
        assertFalse(result.isSatisfied());
    }
}
