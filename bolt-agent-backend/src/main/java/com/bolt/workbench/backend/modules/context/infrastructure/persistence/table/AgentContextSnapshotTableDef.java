package com.bolt.workbench.backend.modules.context.infrastructure.persistence.table;

/**
 * agent_context_snapshot 表定义常量，供查询构建复用。
 */
public final class AgentContextSnapshotTableDef {
    public static final String TABLE = "agent_context_snapshot";
    public static final String ID = "id";
    public static final String RUN_ID = "run_id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String REQUEST_MESSAGE_ID = "request_message_id";
    public static final String ASSISTANT_MESSAGE_ID = "assistant_message_id";
    public static final String PROVIDER = "provider";
    public static final String MODEL = "model";
    public static final String CHAT_MODE = "chat_mode";
    public static final String STATUS = "status";
    public static final String SUMMARY_TEXT = "summary_text";
    public static final String CONTEXT_BUFFER_TEXT = "context_buffer_text";
    public static final String CONTEXT_BUFFER_STORED = "context_buffer_stored";
    public static final String CONTEXT_BUFFER_HASH = "context_buffer_hash";
    public static final String SELECTED_FILE_COUNT = "selected_file_count";
    public static final String TOTAL_FILE_COUNT = "total_file_count";
    public static final String CANDIDATE_FILE_COUNT = "candidate_file_count";
    public static final String INCLUDED_FILE_COUNT = "included_file_count";
    public static final String IGNORED_FILE_COUNT = "ignored_file_count";
    public static final String LOCKED_FILE_COUNT = "locked_file_count";
    public static final String SUMMARY_CHAR_COUNT = "summary_char_count";
    public static final String CONTEXT_CHAR_COUNT = "context_char_count";
    public static final String ESTIMATED_INPUT_TOKENS = "estimated_input_tokens";
    public static final String MESSAGES_HASH = "messages_hash";
    public static final String WORKSPACE_INDEX_HASH = "workspace_index_hash";
    public static final String LOCKED_FILES_HASH = "locked_files_hash";
    public static final String IGNORED_PATHS_HASH = "ignored_paths_hash";
    public static final String MODEL_SELECTION_HASH = "model_selection_hash";
    public static final String RUNTIME_OPTIONS_HASH = "runtime_options_hash";
    public static final String INPUT_FINGERPRINT = "input_fingerprint";
    public static final String SUMMARY_PROMPT_TEMPLATE_ID = "summary_prompt_template_id";
    public static final String SUMMARY_PROMPT_TEMPLATE_VERSION = "summary_prompt_template_version";
    public static final String SELECTOR_PROMPT_TEMPLATE_ID = "selector_prompt_template_id";
    public static final String SELECTOR_PROMPT_TEMPLATE_VERSION = "selector_prompt_template_version";
    public static final String CONTEXT_POLICY_VERSION = "context_policy_version";
    public static final String SUMMARY_LATENCY_MS = "summary_latency_ms";
    public static final String FILE_INDEX_LATENCY_MS = "file_index_latency_ms";
    public static final String FILE_SELECTION_LATENCY_MS = "file_selection_latency_ms";
    public static final String RENDER_LATENCY_MS = "render_latency_ms";
    public static final String TOTAL_LATENCY_MS = "total_latency_ms";
    public static final String TRACE_JSON = "trace_json";
    public static final String USAGE_JSON = "usage_json";
    public static final String METADATA_JSON = "metadata_json";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";

    private AgentContextSnapshotTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
