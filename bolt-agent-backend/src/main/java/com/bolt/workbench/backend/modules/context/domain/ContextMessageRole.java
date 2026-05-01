package com.bolt.workbench.backend.modules.context.domain;

/**
 * 对齐旧聊天消息角色，避免后续清洗与摘要逻辑直接依赖裸字符串。
 */
public enum ContextMessageRole {
    USER,
    ASSISTANT,
    SYSTEM,
    TOOL,
    UNKNOWN;

    /**
     * 将外部角色值归一化为领域枚举，未知值保留为 UNKNOWN 以便后续链路显式处理。
     */
    public static ContextMessageRole fromValue(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        return switch (value.trim().toLowerCase()) {
            case "user" -> USER;
            case "assistant" -> ASSISTANT;
            case "system" -> SYSTEM;
            case "tool" -> TOOL;
            default -> UNKNOWN;
        };
    }
}
