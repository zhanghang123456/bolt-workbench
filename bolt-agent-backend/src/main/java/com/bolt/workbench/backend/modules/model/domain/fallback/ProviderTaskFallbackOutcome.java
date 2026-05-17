package com.bolt.workbench.backend.modules.model.domain.fallback;

/**
 * 任务级 fallback 的稳定结果枚举，只覆盖 2.5.7-2.5.8 已冻结的 outcome。
 */
public enum ProviderTaskFallbackOutcome {
    PRIMARY_SUCCEEDED,
    BACKUP_SUCCEEDED,
    RETURNED_ORIGINAL_PROMPT,
    SUMMARY_SKIPPED,
    HEURISTIC_FILE_SELECTION_USED,
    PG_SNAPSHOT_USED,
    STATIC_CATALOG_USED
}
