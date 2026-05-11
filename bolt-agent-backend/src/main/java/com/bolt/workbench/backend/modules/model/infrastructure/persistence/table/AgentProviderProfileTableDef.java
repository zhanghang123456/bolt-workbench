package com.bolt.workbench.backend.modules.model.infrastructure.persistence.table;

/**
 * agent_provider_profile 表定义常量，供仓储查询构建复用。
 */
public final class AgentProviderProfileTableDef {
    public static final String TABLE = "agent_provider_profile";
    public static final String ID = "id";
    public static final String PROFILE_KEY = "profile_key";
    public static final String PROFILE_NAME = "profile_name";
    public static final String PROVIDER = "provider";
    public static final String SCOPE = "scope";
    public static final String SCOPE_TARGET_ID = "scope_target_id";
    public static final String ENABLED = "enabled";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";
    public static final String DELETED_AT = "deleted_at";

    private AgentProviderProfileTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
