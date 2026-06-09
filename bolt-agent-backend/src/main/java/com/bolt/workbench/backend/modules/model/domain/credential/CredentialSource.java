package com.bolt.workbench.backend.modules.model.domain.credential;

/**
 * 统一描述运行时 credential 的来源，兼容 legacy 与 profile 解析路径。
 */
public enum CredentialSource {
    REQUEST_BODY,
    REQUEST_HEADER,
    LEGACY_COOKIE,
    SERVER_CONFIG,
    PROVIDER_DEFAULT,
    PROFILE_REFERENCE,
    WORKSPACE_SECRET,
    USER_SECRET,
    TENANT_SECRET,
    SYSTEM_SECRET,
    REQUEST_OVERRIDE,
    UNKNOWN
}
