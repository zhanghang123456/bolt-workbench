package com.bolt.workbench.backend.modules.context.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.context.domain.repository.ContextSelectedFileRepository;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.converter.ContextSnapshotPersistenceConverter;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity.AgentContextSelectedFilePo;
import com.bolt.workbench.backend.modules.context.infrastructure.persistence.mapper.AgentContextSelectedFileMapper;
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

    @Override
    public List<ContextSelectedFileRecord> createBatch(List<ContextSelectedFileRecord> selectedFiles) {
        try {
            List<ContextSelectedFileRecord> persisted = new ArrayList<>(selectedFiles.size());
            for (ContextSelectedFileRecord record : selectedFiles) {
                if (record.getId() == null) {
                    record.setId(idGenerator.nextId());
                }
                AgentContextSelectedFilePo po = converter.toSelectedFilePo(record);
                selectedFileMapper.insert(po);
                persisted.add(converter.toSelectedFileRecord(po));
            }
            return persisted;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create selected files", ex);
        }
    }
}

