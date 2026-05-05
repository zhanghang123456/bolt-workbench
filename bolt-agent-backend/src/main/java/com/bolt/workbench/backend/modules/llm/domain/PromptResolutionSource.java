package com.bolt.workbench.backend.modules.llm.domain;

/**
 * Prompt 解析结果来源，用于 trace、snapshot 与调试。
 */
public enum PromptResolutionSource {
    DATABASE,
    CACHE,
    IN_MEMORY_FALLBACK,
    EMERGENCY_DEFAULT
}
