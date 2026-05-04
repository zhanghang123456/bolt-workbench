package com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSelectedFilePo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSnapshotPo;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 负责 ContextSnapshot 相关领域对象与 PO 转换。
 */
@Component
@RequiredArgsConstructor
public class ContextSnapshotPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public AgentContextSnapshotPo toSnapshotPo(ContextSnapshotRecord record) {
        return AgentContextSnapshotPo.builder()
                .id(record.getId())
                .runId(record.getRunId())
                .conversationId(record.getConversationId())
                .summaryText(record.getSummaryText())
                .contextBufferText(record.getContextBufferText())
                .selectedFileCount(record.getSelectedFileCount())
                .totalFileCount(record.getTotalFileCount())
                .ignoredFileCount(record.getIgnoredFileCount())
                .lockedFileCount(record.getLockedFileCount())
                .usageJson(jsonColumnMapper.toJson(record.getUsage()))
                .snapshotJson(jsonColumnMapper.toJson(record.getSnapshot()))
                .createdAt(record.getCreatedAt())
                .build();
    }

    public ContextSnapshotRecord toSnapshotRecord(AgentContextSnapshotPo po) {
        return ContextSnapshotRecord.builder()
                .id(po.getId())
                .runId(po.getRunId())
                .conversationId(po.getConversationId())
                .summaryText(po.getSummaryText())
                .contextBufferText(po.getContextBufferText())
                .selectedFileCount(po.getSelectedFileCount())
                .totalFileCount(po.getTotalFileCount())
                .ignoredFileCount(po.getIgnoredFileCount())
                .lockedFileCount(po.getLockedFileCount())
                .usage(jsonColumnMapper.toMap(po.getUsageJson()))
                .snapshot(jsonColumnMapper.toMap(po.getSnapshotJson()))
                .createdAt(po.getCreatedAt())
                .build();
    }

    public AgentContextSelectedFilePo toSelectedFilePo(ContextSelectedFileRecord record) {
        return AgentContextSelectedFilePo.builder()
                .id(record.getId())
                .snapshotId(record.getSnapshotId())
                .path(record.getPath())
                .fileType(record.getFileType())
                .reason(record.getReason())
                .charCount(record.getCharCount())
                .tokenEstimate(record.getTokenEstimate())
                .contentHash(record.getContentHash())
                .createdAt(record.getCreatedAt())
                .build();
    }

    public ContextSelectedFileRecord toSelectedFileRecord(AgentContextSelectedFilePo po) {
        return ContextSelectedFileRecord.builder()
                .id(po.getId())
                .snapshotId(po.getSnapshotId())
                .path(po.getPath())
                .fileType(po.getFileType())
                .reason(po.getReason())
                .charCount(po.getCharCount())
                .tokenEstimate(po.getTokenEstimate())
                .contentHash(po.getContentHash())
                .createdAt(po.getCreatedAt())
                .build();
    }
}

