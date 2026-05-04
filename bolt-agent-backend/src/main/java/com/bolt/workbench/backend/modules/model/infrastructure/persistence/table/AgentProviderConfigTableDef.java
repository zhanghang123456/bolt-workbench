package com.bolt.workbench.backend.modules.model.infrastructure.persistence.table;

/**
 * agent_provider_config 表定义常量，供查询构建复用。
 */
public final class AgentProviderConfigTableDef {
    public static final String TABLE = "agent_provider_config";
    public static final String ID = "id";
    public static final String PROVIDER = "provider";
    public static final String BASE_URL = "base_url";
    public static final String ENABLED = "enabled";
    public static final String SOURCE = "source";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";
    public static final String METADATA_JSON = "metadata_json";

    private AgentProviderConfigTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

