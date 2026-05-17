package com.bolt.workbench.backend.modules.model.application.metrics;

import com.bolt.workbench.backend.modules.model.application.discovery.ModelCatalogLoadSource;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Metrics;
import io.micrometer.core.instrument.Tags;
import java.time.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * MODEL_CATALOG_LOAD 数据源降级指标记录器，只暴露 source/status/provider 等安全维度。
 */
@Slf4j
@Component
public class ModelCatalogLoadMetricsRecorder {

    private final MeterRegistry meterRegistry;

    /**
     * Spring 默认构造使用 Micrometer global registry，避免目录服务强依赖 actuator。
     */
    public ModelCatalogLoadMetricsRecorder() {
        this(Metrics.globalRegistry);
    }

    /**
     * 测试可传入独立 registry 断言 source/status tag。
     */
    public ModelCatalogLoadMetricsRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    /**
     * 记录模型目录加载 count 与 latency；指标异常不影响 `/api/models` 返回。
     */
    public void record(String provider, ModelCatalogLoadSource source, String status, Duration latency) {
        try {
            Tags tags = Tags.of(
                    "use_case", ProviderRuntimeUseCase.MODEL_CATALOG_LOAD.name(),
                    "provider", safe(provider),
                    "source", safe(source == null ? null : source.name()),
                    "status", safe(status));
            meterRegistry.counter("bolt.model_catalog.load.count", tags).increment();
            meterRegistry.timer("bolt.model_catalog.load.latency", tags)
                    .record(latency == null ? Duration.ZERO : latency);
        } catch (RuntimeException exception) {
            log.warn("Model catalog load metrics record failed: {}", exception.toString());
        }
    }

    /**
     * tag 缺失时统一归一为 unknown，避免 null tag 触发 registry 异常。
     */
    private String safe(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}
