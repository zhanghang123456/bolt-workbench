package com.bolt.workbench.backend.modules.context.application.trace;

import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationError;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationStage;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationStageRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationTrace;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextPreparationWarning;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 在 application 层聚合 ContextPreparation trace，确保 trace 只保存小型安全诊断数据。
 */
public class ContextPreparationTraceBuilder {

    private static final String STATUS_COMPLETED = "completed";
    private static final String STATUS_SKIPPED = "skipped";
    private static final String STATUS_FAILED = "failed";

    private final List<ContextPreparationStageRecord> stages = new ArrayList<>();
    private final List<ContextPreparationWarning> warnings = new ArrayList<>();
    private final List<ContextPreparationError> errors = new ArrayList<>();

    /**
     * 记录已完成阶段及耗时，attributes 会被安全过滤后写入 trace。
     */
    public ContextPreparationTraceBuilder completed(
            ContextPreparationStage stage,
            long latencyMs,
            Map<String, Object> attributes) {
        stages.add(stageRecord(stage, STATUS_COMPLETED, null, latencyMs, attributes));
        return this;
    }

    /**
     * 记录跳过阶段的原因，便于区分禁用与无输入等非失败分支。
     */
    public ContextPreparationTraceBuilder skipped(ContextPreparationStage stage, String reason) {
        stages.add(stageRecord(stage, STATUS_SKIPPED, reason, 0L, Map.of("reason", reason)));
        return this;
    }

    /**
     * 记录失败阶段和安全错误摘要，不写入堆栈、prompt 或文件正文。
     */
    public ContextPreparationTraceBuilder failed(
            ContextPreparationStage stage,
            String code,
            String message,
            Throwable throwable) {
        Map<String, Object> metadata = throwable == null
                ? Map.of()
                : Map.of("exception", throwable.getClass().getSimpleName());
        stages.add(stageRecord(stage, STATUS_FAILED, message, 0L, metadata));
        errors.add(ContextPreparationError.builder()
                .stage(stage)
                .code(code)
                .message(message)
                .occurredAt(OffsetDateTime.now())
                .metadata(metadata)
                .build());
        return this;
    }

    /**
     * 记录可降级 warning，stage 为空表示 warning 归属于整体准备链路。
     */
    public ContextPreparationTraceBuilder warning(String code, String message, Map<String, Object> attributes) {
        warnings.add(ContextPreparationWarning.builder()
                .code(code)
                .message(message)
                .occurredAt(OffsetDateTime.now())
                .metadata(safeAttributes(attributes))
                .build());
        return this;
    }

    /**
     * 生成不可变 trace，供结果或后续 snapshot 记录复用。
     */
    public ContextPreparationTrace build() {
        return ContextPreparationTrace.of(stages, warnings, errors);
    }

    /**
     * 统一创建阶段记录，保证 status、耗时和发生时间字段一致。
     */
    private ContextPreparationStageRecord stageRecord(
            ContextPreparationStage stage,
            String status,
            String message,
            long latencyMs,
            Map<String, Object> attributes) {
        return ContextPreparationStageRecord.builder()
                .stage(stage)
                .status(status)
                .message(message)
                .latencyMs(latencyMs)
                .occurredAt(OffsetDateTime.now())
                .metadata(safeAttributes(attributes))
                .build();
    }

    /**
     * 过滤 trace attributes，只保留短文本、数字、布尔和集合数量等小型信息。
     */
    private Map<String, Object> safeAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        attributes.forEach((key, value) -> {
            if (key != null && value != null) {
                sanitized.put(key, safeValue(value));
            }
        });
        return Map.copyOf(sanitized);
    }

    /**
     * 将复杂对象压缩为类型名，避免误把 prompt、buffer 或文件正文写入 trace。
     */
    private Object safeValue(Object value) {
        if (value instanceof String text) {
            return text.length() > 256 ? text.substring(0, 256) : text;
        }
        if (value instanceof Number || value instanceof Boolean || value instanceof Enum<?>) {
            return value;
        }
        if (value instanceof Collection<?> collection) {
            return collection.size();
        }
        return value.getClass().getSimpleName();
    }
}
