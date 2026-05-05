package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 表达 Context 准备中的失败事实，只保存安全错误摘要。
 */
@Value
@Builder
public class ContextPreparationError {

    ContextPreparationStage stage;
    String code;
    String message;
    OffsetDateTime occurredAt;
    @Builder.Default
    Map<String, Object> metadata = Map.of();
}
