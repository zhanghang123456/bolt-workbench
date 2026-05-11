package com.bolt.workbench.backend.modules.model.infrastructure.persistence.table;

/**
 * agent_model_capability_override 表定义常量，集中维护查询字段名。
 */
public final class AgentModelCapabilityOverrideTableDef {
    public static final String TABLE = "agent_model_capability_override";
    public static final String ID = "id";
    public static final String PROVIDER = "provider";
    public static final String MODEL = "model";
    public static final String UPDATED_AT = "updated_at";
    public static final String DELETED_AT = "deleted_at";

    private AgentModelCapabilityOverrideTableDef() {
        // 仅承载常量，避免被误实例化。
    }
}
