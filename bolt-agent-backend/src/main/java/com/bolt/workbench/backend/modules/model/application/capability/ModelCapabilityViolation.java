package com.bolt.workbench.backend.modules.model.application.capability;

import lombok.Builder;
import lombok.Value;

/**
 * 表达会阻断调用的能力违例，供 strict 模式或上层异常映射使用。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityViolation {

    String code;
    String fieldName;
    String message;
    Object requiredValue;
    Object actualValue;
}
