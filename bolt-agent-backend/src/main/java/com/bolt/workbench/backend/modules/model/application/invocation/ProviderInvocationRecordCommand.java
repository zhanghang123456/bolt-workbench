package com.bolt.workbench.backend.modules.model.application.invocation;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * Provider 调用审计记录命令，仅允许携带安全事实和待脱敏 metadata。
 */
@Value
@Builder(toBuilder = true)
public class ProviderInvocationRecordCommand {
    String traceId;
    String runId;
    String conversationId;
    ProviderRuntimeUseCase useCase;
    String provider;
    String model;
    @Singular("metadata")
    Map<String, Object> metadata;
}
