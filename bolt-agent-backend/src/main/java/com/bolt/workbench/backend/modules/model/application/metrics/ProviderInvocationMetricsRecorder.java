package com.bolt.workbench.backend.modules.model.application.metrics;

import com.bolt.workbench.backend.modules.model.application.invocation.ProviderInvocationAttempt;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationStatus;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Provider invocation 最小指标记录器，只使用契约允许的低敏 tag。
 */
@Slf4j
@Component
public class ProviderInvocationMetricsRecorder {

    private final MeterRegistry meterRegistry;

    /**
     * Spring 默认构造使用 Micrometer global registry，避免业务 bean 额外依赖 actuator。
     */
    public ProviderInvocationMetricsRecorder() {
        this(Metrics.globalRegistry);
    }

    /**
     * 测试可传入独立 registry 断言具体 meter 与 tag。
     */
    public ProviderInvocationMetricsRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /**
     * 记录 count 与 latency；指标系统异常会被吞掉，避免影响主调用。
     */
    public void record(ProviderInvocationAttempt attempt, ProviderInvocationStatus status, ProviderFailureCategory failureCategory, Duration latency) {
        try {
            Tags tags = Tags.of(
                    "use_case", safe(attempt == null || attempt.getUseCase() == null ? null : attempt.getUseCase().name()),
                    "provider", safe(attempt == null ? null : attempt.getProvider()),
                    "model", safe(attempt == null ? null : attempt.getModel()),
                    "status", safe(status == null ? null : status.name()),
                    "failure_category", safe(failureCategory == null ? null : failureCategory.name()));
            meterRegistry.counter("bolt.provider.invocation.count", tags).increment();
            meterRegistry.timer("bolt.provider.invocation.latency", tags)
                    .record(latency == null ? Duration.ZERO : latency);
        } catch (RuntimeException exception) {
            log.warn("Provider invocation metrics record failed: {}", exception.toString());
        }
    }

    /**
     * tag 缺失时统一归一为 unknown，避免 null tag 触发 registry 异常。
     */
    private String safe(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}
