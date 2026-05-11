package com.bolt.workbench.backend.modules.model.domain.provider;

/**
 * 标识 Provider 配置解析时的作用域来源，兼容 profile 与 legacy 两类路径。
 */
public enum ProviderConfigScope {
    SYSTEM,
    TENANT,
    USER,
    WORKSPACE,
    REQUEST,
    ENVIRONMENT,
    LEGACY
}
