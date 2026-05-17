package com.bolt.workbench.backend.modules.model.application.metrics;

import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackRecordCommand;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * 任务级 fallback 指标记录器，避免审计事件和 metrics tag 泄露 credential。
 */
@Slf4j
@Component
public class ProviderTaskFallbackMetricsRecorder {

    private final MeterRegistry meterRegistry;

    /**
     * Spring 默认构造使用 Micrometer global registry，保持指标接入低侵入。
     */
    public ProviderTaskFallbackMetricsRecorder() {
        this(Metrics.globalRegistry);
    }

    /**
     * 测试可传入独立 registry 断言 fallback 与 context degradation 计数。
     */
    public ProviderTaskFallbackMetricsRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /**
     * 记录 fallback 计数；Context 降级额外写入 context.degradation 指标。
     */
    public void record(ProviderTaskFallbackRecordCommand command) {
        try {
            Tags tags = Tags.of(
                    "use_case", safe(command == null || command.getUseCase() == null ? null : command.getUseCase().name()),
                    "outcome", safe(command == null || command.getOutcome() == null ? null : command.getOutcome().name()),
                    "failure_category", safe(command == null || command.getFailureCategory() == null ? null : command.getFailureCategory().name()));
            meterRegistry.counter("bolt.provider.task_fallback.count", tags).increment();
            if (isContextUseCase(command == null ? null : command.getUseCase())) {
                meterRegistry.counter("bolt.context.degradation.count", tags).increment();
            }
        } catch (RuntimeException exception) {
            log.warn("Provider task fallback metrics record failed: {}", exception.toString());
        }
    }

    /**
     * context degradation 只统计 Context Summary/File Selection 两类降级。
     */
    private boolean isContextUseCase(ProviderRuntimeUseCase useCase) {
        return useCase == ProviderRuntimeUseCase.CONTEXT_SUMMARY
                || useCase == ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION;
    }

    /**
     * tag 缺失时统一归一为 unknown，避免 null tag 触发 registry 异常。
     */
    private String safe(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}
