package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.table;

/**
 * agent_prompt_template_version 表定义常量，供查询构建复用。
 */
public final class AgentPromptTemplateVersionTableDef {
    public static final String TABLE = "agent_prompt_template_version";
    public static final String ID = "id";
    public static final String TEMPLATE_ID = "template_id";
    public static final String VERSION = "version";
    public static final String CONTENT = "content";
    public static final String MODEL_PATTERN = "model_pattern";
    public static final String PROVIDER_PATTERN = "provider_pattern";
    public static final String CHAT_MODE = "chat_mode";
    public static final String IS_DEFAULT = "is_default";
    public static final String CREATED_AT = "created_at";
    public static final String CREATED_BY = "created_by";
    public static final String CHANGE_NOTE = "change_note";

    private AgentPromptTemplateVersionTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

