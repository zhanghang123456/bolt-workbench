package com.bolt.workbench.backend.modules.model.domain.fallback;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import java.time.OffsetDateTime;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * 任务级 fallback 事件，只保存 provider/model/useCase/outcome 等安全事实。
 */
@Value
@Builder(toBuilder = true)
public class ProviderTaskFallbackEvent {

    String traceId;
    String runId;
    String conversationId;
    ProviderRuntimeUseCase useCase;
    String primaryProvider;
    String primaryModel;
    String backupProvider;
    String backupModel;
    ProviderTaskFallbackOutcome outcome;
    ProviderFailureCategory failureCategory;
    String reason;
    OffsetDateTime occurredAt;
    @Singular("metadata")
    Map<String, Object> metadata;
}
