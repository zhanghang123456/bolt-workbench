package com.bolt.workbench.backend.modules.model.infrastructure.persistence.table;

/**
 * agent_provider_model_cache 表定义常量，供查询构建复用。
 */
public final class AgentProviderModelCacheTableDef {
    public static final String TABLE = "agent_provider_model_cache";
    public static final String ID = "id";
    public static final String PROVIDER = "provider";
    public static final String CACHE_KEY = "cache_key";
    public static final String MODELS_JSON = "models_json";
    public static final String STATUS = "status";
    public static final String CREDENTIAL_SOURCE = "credential_source";
    public static final String FAILURE_CODE = "failure_code";
    public static final String FAILURE_MESSAGE = "failure_message";
    public static final String EXPIRES_AT = "expires_at";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";

    private AgentProviderModelCacheTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
