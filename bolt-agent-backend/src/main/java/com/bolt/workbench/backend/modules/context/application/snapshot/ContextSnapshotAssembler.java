package com.bolt.workbench.backend.modules.context.application.snapshot;

import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshot;

/**
 * 统一定义 ContextSnapshot 装配与 Result 派生边界，确保事实源只来自 snapshot。
 */
public interface ContextSnapshotAssembler {

    /**
     * 根据上下文阶段结果构建领域快照，供持久化与后续派生复用。
     */
    ContextSnapshot assemble(ContextSnapshotBuildCommand command);

    /**
     * 从 snapshot 派生轻量 ContextPreparationResult，避免 Result 膨胀为持久化模型。
     */
    ContextPreparationResult deriveResult(ContextSnapshot snapshot);
}
