package com.bolt.workbench.backend.modules.llm.domain;

/**
 * Prompt 解析结果来源，用于 trace、snapshot 与调试。
 */
public enum PromptResolutionSource {
    PROJECT_FILE,
    DATABASE,
    CACHE,
    SERVER_FALLBACK,
    EMERGENCY_DEFAULT
}
