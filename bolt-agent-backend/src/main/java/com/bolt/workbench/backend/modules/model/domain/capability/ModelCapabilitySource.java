package com.bolt.workbench.backend.modules.model.domain.capability;

/**
 * 记录能力信息来源，避免后续任务混淆静态声明与运行时探测结果。
 */
public enum ModelCapabilitySource {

    STATIC_CATALOG,
    PROVIDER_METADATA,
    RUNTIME_PROBE,
    MANUAL_OVERRIDE,
    UNKNOWN
}
