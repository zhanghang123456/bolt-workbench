package com.bolt.workbench.backend.modules.context.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter.ContextSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSnapshotPo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.mapper.AgentContextSnapshotMapper;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.table.AgentContextSnapshotTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * ContextSnapshot 的 MyBatis 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisContextSnapshotRepository implements ContextSnapshotRepository {

    private final AgentContextSnapshotMapper snapshotMapper;
    private final ContextSnapshotPersistenceConverter converter;
    private final IdGenerator idGenerator;

    /**
     * 创建快照主记录，失败时统一转换为持久化基础设施异常。
     */
    @Override
    public ContextSnapshotRecord create(ContextSnapshotRecord snapshotRecord) {
        try {
            if (snapshotRecord.getId() == null) {
                snapshotRecord.setId(idGenerator.nextId());
            }
            AgentContextSnapshotPo po = converter.toSnapshotPo(snapshotRecord);
            snapshotMapper.insert(po);
            return converter.toSnapshotRecord(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create context snapshot", ex);
        }
    }

    /**
     * 按主键查询单条快照，供 recorder/回放链路复用。
     */
    @Override
    public Optional<ContextSnapshotRecord> findById(Long snapshotId) {
        try {
            AgentContextSnapshotPo po = snapshotMapper.selectOneById(snapshotId);
            return Optional.ofNullable(po).map(converter::toSnapshotRecord);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load context snapshot", ex);
        }
    }

    /**
     * 按 runId 查询快照列表，供后续关联 run 回放或排查。
     */
    @Override
    public List<ContextSnapshotRecord> findByRunId(Long runId) {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where(AgentContextSnapshotTableDef.RUN_ID + " = ?", runId)
                    .orderBy(AgentContextSnapshotTableDef.CREATED_AT + " DESC, " + AgentContextSnapshotTableDef.ID + " DESC");
            return snapshotMapper.selectListByQuery(query).stream().map(converter::toSnapshotRecord).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load context snapshots by run id", ex);
        }
    }

    /**
     * 按会话时间倒序查询最新快照，避免上层直接拼 SQL。
     */
    @Override
    public List<ContextSnapshotRecord> findLatestByConversationId(Long conversationId, int limit) {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where(AgentContextSnapshotTableDef.CONVERSATION_ID + " = ?", conversationId)
                    .orderBy(AgentContextSnapshotTableDef.CREATED_AT + " DESC, " + AgentContextSnapshotTableDef.ID + " DESC")
                    .limit(Math.max(limit, 1));
            return snapshotMapper.selectListByQuery(query).stream().map(converter::toSnapshotRecord).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load latest context snapshots", ex);
        }
    }
}
