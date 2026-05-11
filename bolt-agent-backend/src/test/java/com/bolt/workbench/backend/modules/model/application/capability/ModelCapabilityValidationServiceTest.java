package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.config.ProviderCapabilityConfig;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModelCapabilityValidationServiceTest {

    /**
     * 验证默认模式来自配置，未显式传参时仍按 warn 兼容运行。
     */
    @Test
    void shouldResolveDefaultModeFromConfig() {
        ProviderCapabilityConfig config = new ProviderCapabilityConfig();
        config.setValidationMode(ModelCapabilityValidationMode.WARN);
        ModelCapabilityValidationService service = new ModelCapabilityValidationService(config, new ModelCapabilityApplicationService());

        assertEquals(ModelCapabilityValidationMode.WARN, service.resolveMode(null));
    }

    /**
     * 验证非法 `validation-mode` 会被识别成请求错误，而不是静默回退。
     */
    @Test
    void shouldRejectUnknownValidationMode() {
        ProviderCapabilityConfig config = new ProviderCapabilityConfig();
        ModelCapabilityValidationService service = new ModelCapabilityValidationService(config, new ModelCapabilityApplicationService());

        InvalidRequestException exception = assertThrows(InvalidRequestException.class, () -> service.resolveMode("oops"));

        assertEquals("INVALID_REQUEST", exception.getCode());
        assertEquals("oops", exception.getDetails().get("validationMode"));
    }

    /**
     * 验证 strict 模式在没有候选模型通过时，会抛出统一 capability violation 错误。
     */
    @Test
    void shouldThrowUnifiedCapabilityViolationInStrictMode() {
        ProviderCapabilityConfig config = new ProviderCapabilityConfig();
        config.setValidationMode(ModelCapabilityValidationMode.WARN);
        ModelCapabilityValidationService service = new ModelCapabilityValidationService(config, new ModelCapabilityApplicationService());

        BizException exception = assertThrows(BizException.class, () -> service.throwIfStrictRejected(
                "OpenAI",
                "strict",
                ModelCapabilityRequirement.builder().requiresToolCalling(true).build(),
                Map.of("OpenAI:gpt-4o", List.of(ModelCapabilityViolation.builder()
                        .code("model.capability.unsupported")
                        .fieldName("toolCalling")
                        .message("toolCalling 未满足运行要求")
                        .requiredValue(CapabilitySupport.SUPPORTED)
                        .actualValue(CapabilitySupport.UNSUPPORTED)
                        .build()))));

        assertEquals("MODEL_CAPABILITY_VIOLATION", exception.getCode());
        assertTrue(String.valueOf(exception.getDetails().get("violationsByModel")).contains("toolCalling"));
    }

    /**
     * 验证 warn 模式会返回 warning 结果而不抛异常，保持旧流程兼容。
     */
    @Test
    void shouldKeepWarningsNonBlockingInWarnMode() {
        ProviderCapabilityConfig config = new ProviderCapabilityConfig();
        config.setValidationMode(ModelCapabilityValidationMode.WARN);
        ModelCapabilityValidationService service = new ModelCapabilityValidationService(config, new ModelCapabilityApplicationService());

        ModelCapabilityValidationResult result = service.validate(
                "OpenAI",
                "gpt-4o",
                ModelCapabilityProfile.unknown("OpenAI", "gpt-4o"),
                ModelCapabilityRequirement.builder().requiresStreaming(true).build(),
                null);

        assertTrue(result.hasWarnings());
        assertEquals("model.capability.unknown", result.getWarnings().getFirst().getCode());
    }
}
