package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.table;

/**
 * agent_conversation 表定义常量，供查询构建复用。
 */
public final class AgentConversationTableDef {
    public static final String TABLE = "agent_conversation";
    public static final String ID = "id";
    public static final String USER_ID = "user_id";
    public static final String TENANT_ID = "tenant_id";
    public static final String TITLE = "title";
    public static final String STATUS = "status";
    public static final String SOURCE = "source";
    public static final String WORKSPACE_ID = "workspace_id";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";
    public static final String ARCHIVED_AT = "archived_at";
    public static final String DELETED_AT = "deleted_at";
    public static final String METADATA_JSON = "metadata_json";

    private AgentConversationTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

