package com.bolt.workbench.backend.modules.model.domain.health;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.Value;

/**
 * Provider 调用的被动健康信号，只包含可安全记录的 provider/model/useCase 等事实。
 */
@Value
@Builder
public class ProviderHealthSignal {
    String provider;
    String model;
    ProviderRuntimeUseCase useCase;
    ProviderFailureCategory failureCategory;
    OffsetDateTime occurredAt;
}
