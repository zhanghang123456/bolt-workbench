package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.table;

/**
 * agent_message 表定义常量，供查询构建复用。
 */
public final class AgentMessageTableDef {
    public static final String TABLE = "agent_message";
    public static final String ID = "id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String RUN_ID = "run_id";
    public static final String ROLE = "role";
    public static final String CONTENT_TEXT = "content_text";
    public static final String CONTENT_JSON = "content_json";
    public static final String PROVIDER = "provider";
    public static final String MODEL = "model";
    public static final String SEQUENCE_NO = "sequence_no";
    public static final String CREATED_AT = "created_at";
    public static final String METADATA_JSON = "metadata_json";

    private AgentMessageTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

