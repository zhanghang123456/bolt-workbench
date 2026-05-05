package com.bolt.workbench.backend.modules.context.application.persistence;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationCommand;
import com.bolt.workbench.backend.modules.context.application.ContextPreparationResult;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshot;

/**
 * 定义 ContextSnapshot 最小持久化入口，供 Chat 编排在不改上下文行为的前提下调用。
 */
public interface ContextSnapshotRecorder {

    /**
     * 在 context 阶段完成后记录最小快照；实现方需自行处理降级，不能影响 chat 主流程。
     */
    Long record(ContextSnapshot snapshot);

    /**
     * 旧调用签名仅用于过渡兼容，后续任务应统一迁移到 record(ContextSnapshot)。
     */
    @Deprecated
    default Long record(
            ContextPreparationCommand command,
            ContextPreparationResult result,
            RequestContext requestContext,
            Long runId) {
        return null;
    }
}
