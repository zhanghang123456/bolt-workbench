package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import lombok.Builder;
import lombok.Value;

/**
 * 表达调用方对模型运行能力的最小要求，供 application 层统一校验。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityRequirement {

    boolean requiresStreaming;
    boolean requiresToolCalling;
    boolean requiresStructuredOutput;
    boolean requiresVision;
    boolean requiresImageInput;
    Integer minContextWindow;
    Integer minOutputTokens;
    ModelTaskType taskType;

    /**
     * 判断当前需求是否包含任何能力约束，便于上层快速跳过空校验。
     */
    public boolean requiresCapabilityCheck() {
        return requiresStreaming
                || requiresToolCalling
                || requiresStructuredOutput
                || requiresVision
                || requiresImageInput
                || minContextWindow != null
                || minOutputTokens != null
                || taskType != null;
    }
}
