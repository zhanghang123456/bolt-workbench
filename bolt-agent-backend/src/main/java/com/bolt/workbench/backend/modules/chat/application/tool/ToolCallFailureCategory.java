package com.bolt.workbench.backend.modules.chat.application.tool;

/**
 * 统一收敛工具调用失败大类，便于 ReAct 主链路判定是否自动回灌 observation。
 */
public enum ToolCallFailureCategory {

    INPUT_SCHEMA_ERROR,
    INPUT_SEMANTIC_ERROR,
    TOOL_EXECUTION_ERROR
}
