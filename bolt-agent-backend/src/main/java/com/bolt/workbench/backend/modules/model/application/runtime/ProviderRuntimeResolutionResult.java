package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import lombok.Builder;
import lombok.Value;

/**
 * 返回统一运行时 profile，并保留能力校验结果供 warn 模式消费。
 */
@Value
@Builder(toBuilder = true)
public class ProviderRuntimeResolutionResult {

    ProviderRuntimeProfile runtimeProfile;
    ModelCapabilityValidationResult validationResult;
}
