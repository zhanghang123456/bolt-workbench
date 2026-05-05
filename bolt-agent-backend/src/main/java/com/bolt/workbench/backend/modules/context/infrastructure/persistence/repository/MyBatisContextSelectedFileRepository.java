package com.bolt.workbench.backend.modules.context.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter.ContextSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSelectedFilePo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.mapper.AgentContextSelectedFileMapper;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.table.AgentContextSelectedFileTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * SelectedFile 的 MyBatis 仓储实现，提供批量写入能力。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisContextSelectedFileRepository implements ContextSelectedFileRepository {

    private final AgentContextSelectedFileMapper selectedFileMapper;
    private final ContextSnapshotPersistenceConverter converter;
    private final IdGenerator idGenerator;

    /**
     * 批量写入 selected file，避免逐条阻塞插入带来的开销。
     */
    @Override
    public List<ContextSelectedFileRecord> createBatch(List<ContextSelectedFileRecord> selectedFiles) {
        try {
            List<AgentContextSelectedFilePo> batch = new ArrayList<>(selectedFiles.size());
            for (ContextSelectedFileRecord record : selectedFiles) {
                if (record.getId() == null) {
                    record.setId(idGenerator.nextId());
                }
                batch.add(converter.toSelectedFilePo(record));
            }
            if (!batch.isEmpty()) {
                selectedFileMapper.insertBatch(batch);
            }
            return batch.stream().map(converter::toSelectedFileRecord).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create selected files", ex);
        }
    }

    /**
     * 按 snapshotId 查询选中文件，供快照详情回放或排查使用。
     */
    @Override
    public List<ContextSelectedFileRecord> findBySnapshotId(Long snapshotId) {
        try {
            QueryWrapper query = QueryWrapper.create()
                    .where(AgentContextSelectedFileTableDef.SNAPSHOT_ID + " = ?", snapshotId)
                    .orderBy(AgentContextSelectedFileTableDef.SELECTION_RANK + " ASC, " + AgentContextSelectedFileTableDef.ID + " ASC");
            return selectedFileMapper.selectListByQuery(query).stream().map(converter::toSelectedFileRecord).toList();
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load selected files", ex);
        }
    }
}
