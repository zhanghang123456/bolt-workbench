package com.bolt.workbench.backend.modules.context.domain.snapshot;

/**
 * 标记文件进入候选集或上下文 buffer 的来源。
 */
public enum ContextSelectionSource {
    LLM_SELECTOR,
    USER_ATTACHED,
    CURRENT_FILE,
    RECENTLY_MODIFIED,
    LOCKED_FILE,
    HEURISTIC_FALLBACK,
    FALLBACK,
    SYSTEM_REQUIRED
}
