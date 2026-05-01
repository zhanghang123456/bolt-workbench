package com.bolt.workbench.backend.modules.context.domain;

/**
 * 对齐旧前端 files map 的两种条目类型，避免后续逻辑直接依赖裸字符串。
 */
public enum WorkspaceFileType {
    FILE,
    FOLDER;

    /**
     * 将旧前端 type 字段归一化为领域枚举，未知值默认按文件处理以保持兼容入口宽松。
     */
    public static WorkspaceFileType fromLegacyType(String legacyType) {
        if ("folder".equalsIgnoreCase(legacyType)) {
            return FOLDER;
        }
        return FILE;
    }
}
