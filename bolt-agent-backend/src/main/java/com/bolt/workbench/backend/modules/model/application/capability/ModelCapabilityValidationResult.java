package com.bolt.workbench.backend.modules.model.application.capability;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.util.List;

/**
 * 聚合能力校验结果，让上层按 warning 或 violation 决定是否继续执行。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityValidationResult {

    @Singular
    List<ModelCapabilityWarning> warnings;
    @Singular
    List<ModelCapabilityViolation> violations;

    /**
     * 创建空结果，供无需求或关闭校验时复用。
     */
    public static ModelCapabilityValidationResult empty() {
        return ModelCapabilityValidationResult.builder().build();
    }

    /**
     * 判断当前结果是否包含阻断执行的违例。
     */
    public boolean hasViolations() {
        return violations != null && !violations.isEmpty();
    }

    /**
     * 判断当前结果是否包含非阻断性警告。
     */
    public boolean hasWarnings() {
        return warnings != null && !warnings.isEmpty();
    }

    /**
     * 只有没有 violation 时，当前能力校验才可视为通过。
     */
    public boolean isSatisfied() {
        return !hasViolations();
    }
}
