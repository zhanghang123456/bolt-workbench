package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.chat.domain.repository.ChatRunUsageRepository;
import com.bolt.workbench.backend.modules.chat.domain.run.ChatRunUsageRecord;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.converter.ChatRunPersistenceConverter;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity.AgentChatRunUsagePo;
import com.bolt.workbench.backend.modules.chat.infrastructure.persistence.mapper.AgentChatRunUsageMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * ChatRun usage 仓储实现，聚焦完成态的 usage 落库。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisChatRunUsageRepository implements ChatRunUsageRepository {

    private final AgentChatRunUsageMapper usageMapper;
    private final ChatRunPersistenceConverter converter;
    private final IdGenerator idGenerator;

    @Override
    public ChatRunUsageRecord create(ChatRunUsageRecord usageRecord) {
        return insert(usageRecord);
    }

    @Override
    public ChatRunUsageRecord upsertByRunId(ChatRunUsageRecord usageRecord) {
        try {
            AgentChatRunUsagePo existing = usageMapper.selectOneByRunId(usageRecord.getRunId());
            if (existing == null) {
                return insert(usageRecord);
            }
            existing.setInputTokens(usageRecord.getInputTokens());
            existing.setOutputTokens(usageRecord.getOutputTokens());
            existing.setTotalTokens(usageRecord.getTotalTokens());
            existing.setReasoningTokens(usageRecord.getReasoningTokens());
            existing.setCachedTokens(usageRecord.getCachedTokens());
            existing.setRawUsageJson(converter.toUsagePo(usageRecord).getRawUsageJson());
            if (usageRecord.getCreatedAt() != null) {
                existing.setCreatedAt(usageRecord.getCreatedAt());
            }
            usageMapper.update(existing);
            return converter.toUsageRecord(existing);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to upsert chat run usage", ex);
        }
    }

    private ChatRunUsageRecord insert(ChatRunUsageRecord usageRecord) {
        try {
            ChatRunUsageRecord recordToPersist = usageRecord;
            if (usageRecord.getId() == null) {
                usageRecord.setId(idGenerator.nextId());
                recordToPersist = usageRecord;
            }
            AgentChatRunUsagePo po = converter.toUsagePo(recordToPersist);
            usageMapper.insert(po);
            return converter.toUsageRecord(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create chat run usage", ex);
        }
    }
}

