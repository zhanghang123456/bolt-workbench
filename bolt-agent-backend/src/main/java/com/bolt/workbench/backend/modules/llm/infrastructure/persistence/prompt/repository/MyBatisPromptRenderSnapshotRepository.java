package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshot;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderSnapshotRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter.PromptRenderSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptRenderSnapshotPo;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.mapper.PromptRenderSnapshotMapper;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * PromptRenderSnapshot 的 MyBatis-Flex 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisPromptRenderSnapshotRepository implements PromptRenderSnapshotRepository {

    private final PromptRenderSnapshotMapper snapshotMapper;
    private final PromptRenderSnapshotPersistenceConverter converter;
    private final IdGenerator idGenerator;

    @Override
    public PromptRenderSnapshot save(PromptRenderSnapshot snapshot) {
        try {
            if (snapshot.getId() == null || snapshot.getId().isBlank()) {
                snapshot.setId(String.valueOf(idGenerator.nextId()));
            }
            if (snapshot.getCreatedAt() == null) {
                snapshot.setCreatedAt(OffsetDateTime.now());
            }
            PromptRenderSnapshotPo po = converter.toPo(snapshot);
            if (snapshotMapper.selectOneById(po.getId()) == null) {
                snapshotMapper.insert(po);
            } else {
                snapshotMapper.update(po);
            }
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to save prompt render snapshot", ex);
        }
    }

    @Override
    public Optional<PromptRenderSnapshot> findById(String id) {
        try {
            PromptRenderSnapshotPo po = snapshotMapper.selectOneById(Long.parseLong(id));
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt render snapshot", ex);
        }
    }

    @Override
    public List<PromptRenderSnapshot> findByRunId(String runId) {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where("run_id = ?", runId)
                    .orderBy("created_at DESC, id DESC");
            return snapshotMapper.selectListByQuery(query).stream().map(converter::toDomain).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load prompt render snapshots by run id", ex);
        }
    }
}
