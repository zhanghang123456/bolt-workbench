package com.bolt.workbench.backend.modules.model.application.runtime;

/**
 * 标识运行时解析发生在哪条业务链路，便于后续按 use case 追加差异化治理。
 */
public enum ProviderRuntimeUseCase {
    LLM_CALL,
    @Deprecated
    PROMPT_ENHANCEMENT,
    @Deprecated
    CHAT_SUMMARY,
    @Deprecated
    CONTEXT_SELECTION,
    CHAT_STREAM,
    PROMPT_ENHANCE,
    CONTEXT_SUMMARY,
    CONTEXT_FILE_SELECTION,
    MODEL_CATALOG_LOAD
}
