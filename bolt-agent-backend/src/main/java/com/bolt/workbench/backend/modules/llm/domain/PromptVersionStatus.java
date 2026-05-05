package com.bolt.workbench.backend.modules.llm.domain;

/**
 * Prompt 模板版本状态。线上解析默认只允许 PUBLISHED。
 */
public enum PromptVersionStatus {
    DRAFT,
    PUBLISHED,
    ARCHIVED,
    DEPRECATED
}
