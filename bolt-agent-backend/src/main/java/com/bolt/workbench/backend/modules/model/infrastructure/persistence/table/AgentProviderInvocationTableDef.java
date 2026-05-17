package com.bolt.workbench.backend.modules.model.infrastructure.persistence.table;

/**
 * agent_provider_invocation 表字段常量，避免 repository 中散落字符串。
 */
public final class AgentProviderInvocationTableDef {
    public static final String TABLE = "agent_provider_invocation";
    public static final String ID = "id";
    public static final String TRACE_ID = "trace_id";
    public static final String RUN_ID = "run_id";
    public static final String CONVERSATION_ID = "conversation_id";
    public static final String USE_CASE = "use_case";
    public static final String PROVIDER = "provider";
    public static final String MODEL = "model";
    public static final String STATUS = "status";
    public static final String FAILURE_CATEGORY = "failure_category";
    public static final String STARTED_AT = "started_at";
    public static final String FINISHED_AT = "finished_at";
    public static final String CREATED_AT = "created_at";

    private AgentProviderInvocationTableDef() {
        // 常量类不允许实例化。
    }
}
