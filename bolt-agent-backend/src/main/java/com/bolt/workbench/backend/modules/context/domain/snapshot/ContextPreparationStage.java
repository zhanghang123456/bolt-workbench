package com.bolt.workbench.backend.modules.context.domain.snapshot;

/**
 * 记录 Context 准备链路中可追踪的阶段节点。
 */
public enum ContextPreparationStage {
    CREATED,
    MESSAGE_SANITIZED,
    COMMAND_PARSED,
    SUMMARY_SKIPPED,
    SUMMARY_REUSED,
    SUMMARY_GENERATED,
    SUMMARY_FAILED,
    WORKSPACE_INDEXED,
    WORKSPACE_INDEX_FAILED,
    FILE_SELECTION_SKIPPED,
    FILE_SELECTION_COMPLETED,
    FILE_SELECTION_FAILED,
    BUFFER_RENDERED,
    BUFFER_RENDER_FAILED,
    SNAPSHOT_RECORDED,
    FAILED
}
