package com.bolt.workbench.backend.modules.model.domain.invocation;

/**
 * Provider 调用审计终态；本阶段不逐 token 记录中间状态。
 */
public enum ProviderInvocationStatus {
    COMPLETED,
    FAILED
}
