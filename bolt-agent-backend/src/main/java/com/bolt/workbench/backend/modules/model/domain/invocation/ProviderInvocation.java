package com.bolt.workbench.backend.modules.model.domain.invocation;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * Provider 调用审计事实，只保存脱敏后的 provider/model/useCase/status/usage 等最小字段。
 */
@Value
@Builder(toBuilder = true)
public class ProviderInvocation {
    ProviderInvocationId id;
    String traceId;
    String runId;
    String conversationId;
    ProviderRuntimeUseCase useCase;
    String provider;
    String model;
    ProviderInvocationStatus status;
    ProviderFailureCategory failureCategory;
    String errorCode;
    String errorMessage;
    OffsetDateTime startedAt;
    OffsetDateTime finishedAt;
    Long latencyMs;
    Integer inputTokens;
    Integer outputTokens;
    Integer totalTokens;
    @Singular("metadata")
    Map<String, Object> metadata;
    OffsetDateTime createdAt;
}
