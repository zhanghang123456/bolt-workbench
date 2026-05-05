package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunRecord;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunPo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunUsagePo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 负责 ChatRun 领域对象与 PO 的双向转换，集中处理 JSON 字段映射。
 */
@Component
@RequiredArgsConstructor
public class ChatRunPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public AgentChatRunPo toPo(ChatRunRecord record) {
        return AgentChatRunPo.builder()
                .id(record.getId())
                .conversationId(record.getConversationId())
                .requestMessageId(record.getRequestMessageId())
                .assistantMessageId(record.getAssistantMessageId())
                .contextSnapshotId(record.getContextSnapshotId())
                .provider(record.getProvider())
                .model(record.getModel())
                .status(record.getStatus())
                .mode(record.getMode())
                .createdAt(record.getCreatedAt())
                .startedAt(record.getStartedAt())
                .contextPreparedAt(record.getContextPreparedAt())
                .firstTokenAt(record.getFirstTokenAt())
                .finishedAt(record.getFinishedAt())
                .finishReason(record.getFinishReason())
                .errorCode(record.getErrorCode())
                .errorMessage(record.getErrorMessage())
                .errorDetail(record.getErrorDetail())
                .traceId(record.getTraceId())
                .requestMetadataJson(jsonColumnMapper.toJson(record.getRequestMetadata()))
                .runtimeOptionsJson(jsonColumnMapper.toJson(record.getRuntimeOptions()))
                .extraJson(jsonColumnMapper.toJson(record.getExtra()))
                .build();
    }

    public ChatRunRecord toRecord(AgentChatRunPo po) {
        return ChatRunRecord.builder()
                .id(po.getId())
                .conversationId(po.getConversationId())
                .requestMessageId(po.getRequestMessageId())
                .assistantMessageId(po.getAssistantMessageId())
                .contextSnapshotId(po.getContextSnapshotId())
                .provider(po.getProvider())
                .model(po.getModel())
                .status(po.getStatus())
                .mode(po.getMode())
                .createdAt(po.getCreatedAt())
                .startedAt(po.getStartedAt())
                .contextPreparedAt(po.getContextPreparedAt())
                .firstTokenAt(po.getFirstTokenAt())
                .finishedAt(po.getFinishedAt())
                .finishReason(po.getFinishReason())
                .errorCode(po.getErrorCode())
                .errorMessage(po.getErrorMessage())
                .errorDetail(po.getErrorDetail())
                .traceId(po.getTraceId())
                .requestMetadata(jsonColumnMapper.toMap(po.getRequestMetadataJson()))
                .runtimeOptions(jsonColumnMapper.toMap(po.getRuntimeOptionsJson()))
                .extra(jsonColumnMapper.toMap(po.getExtraJson()))
                .build();
    }

    public AgentChatRunUsagePo toUsagePo(ChatRunUsageRecord record) {
        return AgentChatRunUsagePo.builder()
                .id(record.getId())
                .runId(record.getRunId())
                .inputTokens(record.getInputTokens())
                .outputTokens(record.getOutputTokens())
                .totalTokens(record.getTotalTokens())
                .reasoningTokens(record.getReasoningTokens())
                .cachedTokens(record.getCachedTokens())
                .rawUsageJson(jsonColumnMapper.toJson(record.getRawUsage()))
                .createdAt(record.getCreatedAt())
                .build();
    }

    public ChatRunUsageRecord toUsageRecord(AgentChatRunUsagePo po) {
        return ChatRunUsageRecord.builder()
                .id(po.getId())
                .runId(po.getRunId())
                .inputTokens(po.getInputTokens())
                .outputTokens(po.getOutputTokens())
                .totalTokens(po.getTotalTokens())
                .reasoningTokens(po.getReasoningTokens())
                .cachedTokens(po.getCachedTokens())
                .rawUsage(jsonColumnMapper.toMap(po.getRawUsageJson()))
                .createdAt(po.getCreatedAt())
                .build();
    }
}

