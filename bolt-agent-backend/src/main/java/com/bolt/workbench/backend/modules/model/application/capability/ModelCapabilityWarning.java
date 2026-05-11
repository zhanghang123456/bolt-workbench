package com.bolt.workbench.backend.modules.model.application.capability;

import lombok.Builder;
import lombok.Value;

/**
 * 表达不会立即阻断调用的能力风险，供 warn 模式或兼容提示使用。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityWarning {

    String code;
    String fieldName;
    String message;
    Object requiredValue;
    Object actualValue;
}
