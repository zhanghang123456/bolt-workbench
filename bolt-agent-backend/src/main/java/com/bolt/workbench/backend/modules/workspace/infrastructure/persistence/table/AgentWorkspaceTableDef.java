package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.table;

/**
 * agent_workspace 表定义常量。
 */
public final class AgentWorkspaceTableDef {

    public static final String TABLE = "agent_workspace";
    public static final String ID = "id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String CURRENT_REVISION_NO = "current_revision_no";
    public static final String METADATA_JSON = "metadata_json";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";

    private AgentWorkspaceTableDef() {
    }
}
