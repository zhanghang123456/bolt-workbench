package com.bolt.workbench.backend.modules.model.application.fallback;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * 任务级 fallback 记录命令，仅允许携带内部安全摘要。
 */
@Value
@Builder(toBuilder = true)
public class ProviderTaskFallbackRecordCommand {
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
    @Singular("metadata")
    Map<String, Object> metadata;
}
