package com.bolt.workbench.backend.modules.model.application.discovery;

/**
 * 动态模型发现状态摘要，只表达安全状态，不携带 provider 原始响应。
 */
public enum ModelDiscoveryStatus {
    NOT_ATTEMPTED,
    SUCCEEDED,
    FAILED
}
