package com.bolt.workbench.backend.modules.llm.domain;

/**
 * 区分 system 与 user 模板，便于后续按消息角色装配 prompt。
 */
public enum PromptTemplateType {
    SYSTEM,
    USER
}
