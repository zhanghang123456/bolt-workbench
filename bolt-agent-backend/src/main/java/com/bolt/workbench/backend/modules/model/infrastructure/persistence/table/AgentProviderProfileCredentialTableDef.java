package com.bolt.workbench.backend.modules.model.infrastructure.persistence.table;

/**
 * agent_provider_profile_credential 表定义常量，供仓储查询默认 credential 引用。
 */
public final class AgentProviderProfileCredentialTableDef {
    public static final String TABLE = "agent_provider_profile_credential";
    public static final String ID = "id";
    public static final String PROFILE_ID = "profile_id";
    public static final String IS_DEFAULT = "is_default";
    public static final String DELETED_AT = "deleted_at";
    public static final String UPDATED_AT = "updated_at";

    private AgentProviderProfileCredentialTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
