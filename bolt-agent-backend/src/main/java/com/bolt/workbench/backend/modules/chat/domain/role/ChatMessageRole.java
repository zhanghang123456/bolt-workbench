package com.bolt.workbench.backend.modules.chat.domain.role;

/**
 * 统一表达 Chat 消息角色，避免应用层直接依赖裸字符串判断角色。
 */
public enum ChatMessageRole {
    USER,
    ASSISTANT,
    SYSTEM,
    TOOL,
    DATA,
    UNKNOWN;

    /**
     * 将外部角色值归一化为领域枚举，未知值显式保留为 UNKNOWN。
     */
    public static ChatMessageRole fromValue(String value) {
        if (value == null) {
            return UNKNOWN;
        }
        return switch (value.trim().toLowerCase()) {
            case "user" -> USER;
            case "assistant" -> ASSISTANT;
            case "system" -> SYSTEM;
            case "tool" -> TOOL;
            case "data" -> DATA;
            default -> UNKNOWN;
        };
    }
}
