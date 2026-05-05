package com.bolt.workbench.backend.modules.llm.domain;

/**
 * Prompt 模板类型。保留 SYSTEM / USER 兼容现有内存模板，同时补齐 2.4 版本化契约类型。
 */
public enum PromptTemplateType {
    SYSTEM,
    USER,
    CHAT_SYSTEM,
    CHAT_CONTINUATION,
    PROMPT_ENHANCER,
    LLM_DIRECT_CALL,
    CONTEXT_SUMMARY,
    CONTEXT_FILE_SELECTION,
    CONTEXT_BUFFER_UPDATE
}
