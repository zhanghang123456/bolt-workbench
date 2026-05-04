package com.bolt.workbench.backend.modules.context.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSnapshotRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter.ContextSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSnapshotPo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.mapper.AgentContextSnapshotMapper;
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

    @Override
    public Optional<ContextSnapshotRecord> findById(Long snapshotId) {
        try {
            AgentContextSnapshotPo po = snapshotMapper.selectOneById(snapshotId);
            return Optional.ofNullable(po).map(converter::toSnapshotRecord);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load context snapshot", ex);
        }
    }
}

