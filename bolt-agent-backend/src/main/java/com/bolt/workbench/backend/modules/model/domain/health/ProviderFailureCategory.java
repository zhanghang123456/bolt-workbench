package com.bolt.workbench.backend.modules.model.domain.health;

/**
 * Provider 调用失败的稳定分类，供健康、审计、fallback 与 metrics 共用。
 */
public enum ProviderFailureCategory {
    AUTH_FAILED,
    RATE_LIMITED,
    TIMEOUT,
    NETWORK_ERROR,
    PROVIDER_5XX,
    MODEL_NOT_FOUND,
    INVALID_REQUEST,
    CONTEXT_LENGTH_EXCEEDED,
    UNSUPPORTED_CAPABILITY,
    CREDENTIAL_MISSING,
    CONFIGURATION_ERROR,
    UNKNOWN
}
