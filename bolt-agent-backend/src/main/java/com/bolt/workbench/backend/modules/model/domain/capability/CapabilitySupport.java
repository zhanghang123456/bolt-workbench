package com.bolt.workbench.backend.modules.model.domain.capability;

/**
 * 统一表达模型能力支持状态，避免核心能力退化为布尔字段。
 */
public enum CapabilitySupport {

    SUPPORTED,
    UNSUPPORTED,
    UNKNOWN,
    PARTIAL,
    EMULATED;

    /**
     * 判断当前能力是否可直接满足运行时要求。
     */
    public boolean supportsRequirement() {
        return this == SUPPORTED || this == EMULATED;
    }

    /**
     * 判断当前能力是否仍需调用方额外关注兼容风险。
     */
    public boolean needsAttention() {
        return this == UNKNOWN || this == PARTIAL || this == EMULATED;
    }
}
