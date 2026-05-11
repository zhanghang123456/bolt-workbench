package com.bolt.workbench.backend.modules.model.application.capability;

/**
 * 对齐特性开关中的能力校验模式，供上层按风险级别选择行为。
 */
public enum ModelCapabilityValidationMode {

    OFF,
    WARN,
    STRICT
}
