package com.bolt.workbench.backend.modules.context.domain.snapshot;

/**
 * 描述一次 ContextSnapshot 生命周期的最终或中间状态。
 */
public enum ContextSnapshotStatus {
    CREATED,
    COMPLETED,
    PARTIAL,
    FAILED,
    SKIPPED
}
