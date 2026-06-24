package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.table;

/**
 * agent_workspace_revision 表定义常量。
 */
public final class AgentWorkspaceRevisionTableDef {

    public static final String TABLE = "agent_workspace_revision";
    public static final String ID = "id";
    public static final String WORKSPACE_ID = "workspace_id";
    public static final String REVISION_NO = "revision_no";
    public static final String SUMMARY_JSON = "summary_json";
    public static final String CREATED_AT = "created_at";

    private AgentWorkspaceRevisionTableDef() {
    }
}
