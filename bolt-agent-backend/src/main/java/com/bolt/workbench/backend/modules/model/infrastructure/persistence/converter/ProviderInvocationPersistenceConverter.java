package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocation;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationId;
import com.bolt.workbench.backend.modules.model.domain.invocation.ProviderInvocationStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderInvocationPo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Provider invocation 领域对象与 PO 的转换器，集中处理 JSONB 序列化。
 */
@Component
@RequiredArgsConstructor
public class ProviderInvocationPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    /**
     * 将已脱敏领域对象转换为持久化对象，不在此处拼装业务 metadata。
     */
    public AgentProviderInvocationPo toPo(ProviderInvocation invocation) {
        if (invocation == null) {
            return null;
        }
        return AgentProviderInvocationPo.builder()
                .id(invocation.getId() == null ? null : invocation.getId().getValue())
                .traceId(invocation.getTraceId())
                .runId(invocation.getRunId())
                .conversationId(invocation.getConversationId())
                .useCase(invocation.getUseCase() == null ? null : invocation.getUseCase().name())
                .provider(invocation.getProvider())
                .model(invocation.getModel())
                .status(invocation.getStatus() == null ? null : invocation.getStatus().name())
                .failureCategory(invocation.getFailureCategory() == null ? null : invocation.getFailureCategory().name())
                .errorCode(invocation.getErrorCode())
                .errorMessage(invocation.getErrorMessage())
                .startedAt(invocation.getStartedAt())
                .finishedAt(invocation.getFinishedAt())
                .latencyMs(invocation.getLatencyMs())
                .inputTokens(invocation.getInputTokens())
                .outputTokens(invocation.getOutputTokens())
                .totalTokens(invocation.getTotalTokens())
                .metadataJson(jsonColumnMapper.toJson(invocation.getMetadata()))
                .createdAt(invocation.getCreatedAt())
                .build();
    }

    /**
     * 查询审计记录时只返回领域对象，避免 PO 泄漏到 application/domain 层。
     */
    public ProviderInvocation toDomain(AgentProviderInvocationPo po) {
        if (po == null) {
            return null;
        }
        return ProviderInvocation.builder()
                .id(ProviderInvocationId.of(po.getId()))
                .traceId(po.getTraceId())
                .runId(po.getRunId())
                .conversationId(po.getConversationId())
                .useCase(parseEnum(ProviderRuntimeUseCase.class, po.getUseCase()))
                .provider(po.getProvider())
                .model(po.getModel())
                .status(parseEnum(ProviderInvocationStatus.class, po.getStatus()))
                .failureCategory(parseEnum(ProviderFailureCategory.class, po.getFailureCategory()))
                .errorCode(po.getErrorCode())
                .errorMessage(po.getErrorMessage())
                .startedAt(po.getStartedAt())
                .finishedAt(po.getFinishedAt())
                .latencyMs(po.getLatencyMs())
                .inputTokens(po.getInputTokens())
                .outputTokens(po.getOutputTokens())
                .totalTokens(po.getTotalTokens())
                .metadata(jsonColumnMapper.toMap(po.getMetadataJson()))
                .createdAt(po.getCreatedAt())
                .build();
    }

    private <T extends Enum<T>> T parseEnum(Class<T> enumType, String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Enum.valueOf(enumType, value);
    }
}
