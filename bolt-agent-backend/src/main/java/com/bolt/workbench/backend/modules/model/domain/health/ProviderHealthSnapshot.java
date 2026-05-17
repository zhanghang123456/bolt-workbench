package com.bolt.workbench.backend.modules.model.domain.health;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.Value;

/**
 * Provider 被动健康快照，用于后续 fallback/metrics 读取最近成功或失败事实。
 */
@Value
@Builder
public class ProviderHealthSnapshot {
    String provider;
    String model;
    ProviderRuntimeUseCase useCase;
    ProviderHealthStatus status;
    ProviderFailureCategory lastFailureCategory;
    long successCount;
    long failureCount;
    OffsetDateTime lastSuccessAt;
    OffsetDateTime lastFailureAt;
}
