package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.util.List;
import lombok.Builder;
import lombok.Value;

/**
 * 聚合 Context 准备阶段、warning 与 error，保持领域 trace 与传输 DTO 分离。
 */
@Value
@Builder
public class ContextPreparationTrace {

    @Builder.Default
    List<ContextPreparationStageRecord> stages = List.of();
    @Builder.Default
    List<ContextPreparationWarning> warnings = List.of();
    @Builder.Default
    List<ContextPreparationError> errors = List.of();

    /**
     * 创建空 trace，表示尚未记录阶段事实。
     */
    public static ContextPreparationTrace empty() {
        return ContextPreparationTrace.builder().build();
    }

    /**
     * 按调用方提供的事实创建 trace，并把 null 列表归一化为空列表。
     */
    public static ContextPreparationTrace of(
            List<ContextPreparationStageRecord> stages,
            List<ContextPreparationWarning> warnings,
            List<ContextPreparationError> errors) {
        return ContextPreparationTrace.builder()
                .stages(stages == null ? List.of() : List.copyOf(stages))
                .warnings(warnings == null ? List.of() : List.copyOf(warnings))
                .errors(errors == null ? List.of() : List.copyOf(errors))
                .build();
    }

    /**
     * 判断是否存在降级 warning，供聚合根派生状态使用。
     */
    public boolean hasWarnings() {
        return warnings != null && !warnings.isEmpty();
    }

    /**
     * 判断是否存在失败 error，供聚合根派生状态使用。
     */
    public boolean hasErrors() {
        return errors != null && !errors.isEmpty();
    }
}
