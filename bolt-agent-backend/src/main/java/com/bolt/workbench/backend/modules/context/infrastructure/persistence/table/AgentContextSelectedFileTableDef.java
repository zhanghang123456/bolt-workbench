package com.bolt.workbench.backend.modules.context.infrastructure.persistence.table;

/**
 * agent_context_selected_file 表定义常量，供查询构建复用。
 */
public final class AgentContextSelectedFileTableDef {
    public static final String TABLE = "agent_context_selected_file";
    public static final String ID = "id";
    public static final String SNAPSHOT_ID = "snapshot_id";
    public static final String PATH = "path";
    public static final String FILE_TYPE = "file_type";
    public static final String REASON = "reason";
    public static final String CHAR_COUNT = "char_count";
    public static final String TOKEN_ESTIMATE = "token_estimate";
    public static final String CONTENT_HASH = "content_hash";
    public static final String CREATED_AT = "created_at";

    private AgentContextSelectedFileTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

