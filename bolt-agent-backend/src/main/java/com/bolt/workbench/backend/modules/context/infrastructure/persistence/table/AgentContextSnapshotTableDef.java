package com.bolt.workbench.backend.modules.context.infrastructure.persistence.table;

/**
 * agent_context_snapshot 表定义常量，供查询构建复用。
 */
public final class AgentContextSnapshotTableDef {
    public static final String TABLE = "agent_context_snapshot";
    public static final String ID = "id";
    public static final String RUN_ID = "run_id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String SUMMARY_TEXT = "summary_text";
    public static final String CONTEXT_BUFFER_TEXT = "context_buffer_text";
    public static final String SELECTED_FILE_COUNT = "selected_file_count";
    public static final String TOTAL_FILE_COUNT = "total_file_count";
    public static final String IGNORED_FILE_COUNT = "ignored_file_count";
    public static final String LOCKED_FILE_COUNT = "locked_file_count";
    public static final String USAGE_JSON = "usage_json";
    public static final String SNAPSHOT_JSON = "snapshot_json";
    public static final String CREATED_AT = "created_at";

    private AgentContextSnapshotTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

