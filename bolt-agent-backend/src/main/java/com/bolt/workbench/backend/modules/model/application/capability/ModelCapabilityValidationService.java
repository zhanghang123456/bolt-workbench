package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.config.ProviderCapabilityConfig;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;

/**
 * 在统一入口解析校验模式、记录 warning，并把 strict 违例转换成标准业务异常。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ModelCapabilityValidationService {

    public static final String CAPABILITY_VIOLATION_CODE = "MODEL_CAPABILITY_VIOLATION";

    private final ProviderCapabilityConfig providerCapabilityConfig;
    private final ModelCapabilityApplicationService modelCapabilityApplicationService;

    /**
     * 解析请求覆盖值与默认配置，保证 `validation-mode` 始终落到受控枚举。
     */
    public ModelCapabilityValidationMode resolveMode(String requestedMode) {
        if (requestedMode == null || requestedMode.isBlank()) {
            return providerCapabilityConfig.getValidationMode();
        }
        try {
            return ModelCapabilityValidationMode.valueOf(requestedMode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            throw new InvalidRequestException(
                    "Unsupported validation-mode",
                    details("validationMode", requestedMode, "supportedModes", List.of("off", "warn", "strict")),
                    exception
            );
        }
    }

    /**
     * 统一执行业务能力校验，并在 warn 模式下把风险写入日志而不阻断旧流程。
     */
    public ModelCapabilityValidationResult validate(
            String provider,
            String model,
            ModelCapabilityProfile profile,
            ModelCapabilityRequirement requirement,
            String requestedMode) {
        ModelCapabilityValidationMode mode = resolveMode(requestedMode);
        ModelCapabilityValidationResult result = modelCapabilityApplicationService.validate(profile, requirement, mode);
        if (mode == ModelCapabilityValidationMode.WARN && result.hasWarnings()) {
            log.warn("Model capability validation warning provider={}, model={}, warnings={}", provider, model, result.getWarnings());
        }
        return result;
    }

    /**
     * 当 strict 模式下当前目录范围没有任何满足要求的模型时，抛出统一错误结构。
     */
    public void throwIfStrictRejected(
            String scope,
            String requestedMode,
            ModelCapabilityRequirement requirement,
            Map<String, List<ModelCapabilityViolation>> violationsByModel) {
        if (resolveMode(requestedMode) != ModelCapabilityValidationMode.STRICT || violationsByModel == null
                || violationsByModel.isEmpty()) {
            return;
        }
        throw new BizException(
                CAPABILITY_VIOLATION_CODE,
                "Model capability requirement not satisfied",
                details(
                        "scope", scope,
                        "requirement", requirement,
                        "violationsByModel", violationsByModel));
    }
}
