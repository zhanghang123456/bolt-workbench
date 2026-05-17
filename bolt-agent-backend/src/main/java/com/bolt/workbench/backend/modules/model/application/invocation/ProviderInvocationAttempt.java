package com.bolt.workbench.backend.modules.model.application.invocation;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * 单次 Provider 调用的开始事实，用于在完成或失败时计算延迟。
 */
@Value
@Builder(toBuilder = true)
public class ProviderInvocationAttempt {
    String traceId;
    String runId;
    String conversationId;
    com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase useCase;
    String provider;
    String model;
    OffsetDateTime startedAt;
    @Singular("metadata")
    Map<String, Object> metadata;
}
