package com.bolt.workbench.backend.modules.model.domain.capability;

/**
 * 表达模型生命周期状态，供调用方筛选可用性与灰度风险。
 */
public enum ModelLifecycleStatus {

    AVAILABLE,
    DISABLED,
    DEPRECATED,
    EXPERIMENTAL,
    UNKNOWN
}
