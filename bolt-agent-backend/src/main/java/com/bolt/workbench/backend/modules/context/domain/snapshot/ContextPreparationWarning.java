package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 表达 Context 准备中的可降级问题，不默认影响主链路成功状态。
 */
@Value
@Builder
public class ContextPreparationWarning {

    ContextPreparationStage stage;
    String code;
    String message;
    OffsetDateTime occurredAt;
    @Builder.Default
    Map<String, Object> metadata = Map.of();
}
