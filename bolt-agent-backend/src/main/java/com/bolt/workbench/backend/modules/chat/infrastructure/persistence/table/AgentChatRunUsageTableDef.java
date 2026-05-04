package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.table;

/**
 * agent_chat_run_usage 表定义常量，供查询构建复用。
 */
public final class AgentChatRunUsageTableDef {
    public static final String TABLE = "agent_chat_run_usage";
    public static final String ID = "id";
    public static final String RUN_ID = "run_id";
    public static final String INPUT_TOKENS = "input_tokens";
    public static final String OUTPUT_TOKENS = "output_tokens";
    public static final String TOTAL_TOKENS = "total_tokens";
    public static final String REASONING_TOKENS = "reasoning_tokens";
    public static final String CACHED_TOKENS = "cached_tokens";
    public static final String RAW_USAGE_JSON = "raw_usage_json";
    public static final String CREATED_AT = "created_at";

    private AgentChatRunUsageTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
