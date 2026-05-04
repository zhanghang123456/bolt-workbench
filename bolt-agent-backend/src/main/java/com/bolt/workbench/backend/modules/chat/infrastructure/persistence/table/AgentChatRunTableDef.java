package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.table;

/**
 * agent_chat_run 表定义常量，供查询构建复用。
 */
public final class AgentChatRunTableDef {
    public static final String TABLE = "agent_chat_run";
    public static final String ID = "id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String REQUEST_MESSAGE_ID = "request_message_id";
    public static final String ASSISTANT_MESSAGE_ID = "assistant_message_id";
    public static final String PROVIDER = "provider";
    public static final String MODEL = "model";
    public static final String STATUS = "status";
    public static final String MODE = "mode";
    public static final String CREATED_AT = "created_at";
    public static final String STARTED_AT = "started_at";
    public static final String CONTEXT_PREPARED_AT = "context_prepared_at";
    public static final String FIRST_TOKEN_AT = "first_token_at";
    public static final String FINISHED_AT = "finished_at";
    public static final String FINISH_REASON = "finish_reason";
    public static final String ERROR_CODE = "error_code";
    public static final String ERROR_MESSAGE = "error_message";
    public static final String ERROR_DETAIL = "error_detail";
    public static final String TRACE_ID = "trace_id";
    public static final String REQUEST_METADATA_JSON = "request_metadata_json";
    public static final String RUNTIME_OPTIONS_JSON = "runtime_options_json";
    public static final String EXTRA_JSON = "extra_json";

    private AgentChatRunTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

