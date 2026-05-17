package com.bolt.workbench.backend.modules.model.domain.health;

/**
 * 被动健康状态只表达最近调用信号，不在本阶段承担主动探测职责。
 */
public enum ProviderHealthStatus {
    UNKNOWN,
    HEALTHY,
    DEGRADED
}
