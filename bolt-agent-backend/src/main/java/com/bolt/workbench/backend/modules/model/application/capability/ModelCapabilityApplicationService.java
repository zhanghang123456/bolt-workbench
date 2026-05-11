package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 统一执行业务侧模型能力校验，避免 Chat/LLM/Context 重复拼装判断逻辑。
 */
@Service
public class ModelCapabilityApplicationService {

    /**
     * 按默认 warn 模式执行校验，兼容阶段默认优先返回风险提示而非直接阻断。
     */
    public ModelCapabilityValidationResult validate(
            ModelCapabilityProfile profile,
            ModelCapabilityRequirement requirement) {
        return validate(profile, requirement, ModelCapabilityValidationMode.WARN);
    }

    /**
     * 按指定模式校验模型能力，明确区分 warning、violation 与关闭校验三种行为。
     */
    public ModelCapabilityValidationResult validate(
            ModelCapabilityProfile profile,
            ModelCapabilityRequirement requirement,
            ModelCapabilityValidationMode validationMode) {
        if (profile == null || requirement == null || validationMode == ModelCapabilityValidationMode.OFF
                || !requirement.requiresCapabilityCheck()) {
            return ModelCapabilityValidationResult.empty();
        }

        List<ModelCapabilityWarning> warnings = new ArrayList<>();
        List<ModelCapabilityViolation> violations = new ArrayList<>();

        appendCapabilityResult(warnings, violations, validationMode,
                "streaming", requirement.isRequiresStreaming(), profile.getStreaming());
        appendCapabilityResult(warnings, violations, validationMode,
                "toolCalling", requirement.isRequiresToolCalling(), profile.getToolCalling());
        appendCapabilityResult(warnings, violations, validationMode,
                "structuredOutput", requirement.isRequiresStructuredOutput(), profile.getStructuredOutput());
        appendCapabilityResult(warnings, violations, validationMode,
                "vision", requirement.isRequiresVision(), profile.getVision());
        appendCapabilityResult(warnings, violations, validationMode,
                "imageInput", requirement.isRequiresImageInput(), profile.getImageInput());
        appendThresholdResult(warnings, violations, validationMode,
                "contextWindow", requirement.getMinContextWindow(), profile.getContextWindow());
        appendThresholdResult(warnings, violations, validationMode,
                "maxOutputTokens", requirement.getMinOutputTokens(), profile.getMaxOutputTokens());
        appendTaskTypeResult(warnings, violations, validationMode,
                requirement.getTaskType(), profile.getSupportedTaskTypes());

        return ModelCapabilityValidationResult.builder()
                .warnings(warnings)
                .violations(violations)
                .build();
    }

    /**
     * 校验单项能力支持状态，并把 UNKNOWN 与 UNSUPPORTED 明确区分到不同错误码。
     */
    private void appendCapabilityResult(
            List<ModelCapabilityWarning> warnings,
            List<ModelCapabilityViolation> violations,
            ModelCapabilityValidationMode validationMode,
            String fieldName,
            boolean required,
            CapabilitySupport actualSupport) {
        if (!required) {
            return;
        }

        CapabilitySupport support = actualSupport == null ? CapabilitySupport.UNKNOWN : actualSupport;
        if (support == CapabilitySupport.SUPPORTED) {
            return;
        }
        if (support == CapabilitySupport.EMULATED) {
            warnings.add(ModelCapabilityWarning.builder()
                    .code("model.capability.emulated")
                    .fieldName(fieldName)
                    .message(fieldName + " 仅通过兼容层模拟支持")
                    .requiredValue(CapabilitySupport.SUPPORTED)
                    .actualValue(support)
                    .build());
            return;
        }

        String suffix = switch (support) {
            case PARTIAL -> "partial";
            case UNKNOWN -> "unknown";
            case UNSUPPORTED -> "unsupported";
            default -> "unsupported";
        };
        recordIssue(warnings, violations, validationMode, "model.capability." + suffix,
                fieldName, fieldName + " 未满足运行要求", CapabilitySupport.SUPPORTED, support);
    }

    /**
     * 校验上下文窗口与输出上限等数值要求，缺失值按未知能力处理。
     */
    private void appendThresholdResult(
            List<ModelCapabilityWarning> warnings,
            List<ModelCapabilityViolation> violations,
            ModelCapabilityValidationMode validationMode,
            String fieldName,
            Integer requiredValue,
            Integer actualValue) {
        if (requiredValue == null) {
            return;
        }
        if (actualValue == null) {
            recordIssue(warnings, violations, validationMode, "model.capability.threshold.unknown",
                    fieldName, fieldName + " 未声明", requiredValue, null);
            return;
        }
        if (actualValue < requiredValue) {
            recordIssue(warnings, violations, validationMode, "model.capability.threshold.insufficient",
                    fieldName, fieldName + " 低于最小要求", requiredValue, actualValue);
        }
    }

    /**
     * 校验任务类型适配范围，空集合表示当前画像尚未声明任务覆盖面。
     */
    private void appendTaskTypeResult(
            List<ModelCapabilityWarning> warnings,
            List<ModelCapabilityViolation> violations,
            ModelCapabilityValidationMode validationMode,
            ModelTaskType requiredTaskType,
            Set<ModelTaskType> supportedTaskTypes) {
        if (requiredTaskType == null || requiredTaskType == ModelTaskType.GENERAL) {
            return;
        }
        if (supportedTaskTypes == null || supportedTaskTypes.isEmpty()) {
            recordIssue(warnings, violations, validationMode, "model.task-type.unknown",
                    "taskType", "模型未声明任务类型覆盖范围", requiredTaskType, null);
            return;
        }
        if (!supportedTaskTypes.contains(requiredTaskType) && !supportedTaskTypes.contains(ModelTaskType.GENERAL)) {
            recordIssue(warnings, violations, validationMode, "model.task-type.unsupported",
                    "taskType", "模型未声明支持该任务类型", requiredTaskType, supportedTaskTypes);
        }
    }

    /**
     * 根据校验模式把问题记为 warning 或 violation，保持 application 层语义单一。
     */
    private void recordIssue(
            List<ModelCapabilityWarning> warnings,
            List<ModelCapabilityViolation> violations,
            ModelCapabilityValidationMode validationMode,
            String code,
            String fieldName,
            String message,
            Object requiredValue,
            Object actualValue) {
        if (validationMode == ModelCapabilityValidationMode.WARN) {
            warnings.add(ModelCapabilityWarning.builder()
                    .code(code)
                    .fieldName(fieldName)
                    .message(message)
                    .requiredValue(requiredValue)
                    .actualValue(actualValue)
                    .build());
            return;
        }

        if (validationMode == ModelCapabilityValidationMode.STRICT) {
            violations.add(ModelCapabilityViolation.builder()
                    .code(code)
                    .fieldName(fieldName)
                    .message(message)
                    .requiredValue(requiredValue)
                    .actualValue(actualValue)
                    .build());
        }
    }
}
