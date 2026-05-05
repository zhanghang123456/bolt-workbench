package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 描述单个 Context 准备阶段的执行事实，供 trace 聚合但不承担流程编排。
 */
@Value
@Builder
public class ContextPreparationStageRecord {

    ContextPreparationStage stage;
    String status;
    String message;
    Long latencyMs;
    OffsetDateTime occurredAt;
    @Builder.Default
    Map<String, Object> metadata = Map.of();
}
