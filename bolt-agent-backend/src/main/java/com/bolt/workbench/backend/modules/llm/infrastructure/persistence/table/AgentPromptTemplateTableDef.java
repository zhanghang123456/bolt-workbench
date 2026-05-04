package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.table;

/**
 * agent_prompt_template 表定义常量，供查询构建复用。
 */
public final class AgentPromptTemplateTableDef {
    public static final String TABLE = "agent_prompt_template";
    public static final String ID = "id";
    public static final String TEMPLATE_KEY = "template_key";
    public static final String NAME = "name";
    public static final String TYPE = "type";
    public static final String STATUS = "status";
    public static final String CREATED_AT = "created_at";
    public static final String UPDATED_AT = "updated_at";
    public static final String METADATA_JSON = "metadata_json";

    private AgentPromptTemplateTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}

