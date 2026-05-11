package com.bolt.workbench.backend.modules.model.domain.capability;

/**
 * 标记能力信息的可信度，供后续校验和回退策略参考。
 */
public enum CapabilityConfidence {

    VERIFIED,
    DECLARED,
    INFERRED,
    UNKNOWN
}
