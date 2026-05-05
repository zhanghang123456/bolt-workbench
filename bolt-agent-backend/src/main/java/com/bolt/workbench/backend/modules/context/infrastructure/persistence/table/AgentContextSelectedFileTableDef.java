package com.bolt.workbench.backend.modules.context.infrastructure.persistence.table;

/**
 * agent_context_selected_file 表定义常量，供查询构建复用。
 */
public final class AgentContextSelectedFileTableDef {
    public static final String TABLE = "agent_context_selected_file";
    public static final String ID = "id";
    public static final String SNAPSHOT_ID = "snapshot_id";
    public static final String RUN_ID = "run_id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String PATH = "path";
    public static final String NORMALIZED_PATH = "normalized_path";
    public static final String FILE_TYPE = "file_type";
    public static final String MIME_TYPE = "mime_type";
    public static final String SELECTION_SOURCE = "selection_source";
    public static final String SELECTION_RANK = "selection_rank";
    public static final String REASON = "reason";
    public static final String SELECTED = "selected";
    public static final String INCLUDED = "included";
    public static final String TRUNCATED = "truncated";
    public static final String TRUNCATION_REASON = "truncation_reason";
    public static final String CHAR_COUNT = "char_count";
    public static final String ESTIMATED_TOKENS = "estimated_tokens";
    public static final String CONTENT_HASH = "content_hash";
    public static final String METADATA_JSON = "metadata_json";
    public static final String CREATED_AT = "created_at";

    private AgentContextSelectedFileTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
