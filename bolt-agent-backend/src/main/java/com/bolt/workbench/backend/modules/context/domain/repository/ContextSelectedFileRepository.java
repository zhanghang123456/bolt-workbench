package com.bolt.workbench.backend.modules.context.domain.repository;

import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSelectedFileRecord;
import java.util.List;

/**
 * SelectedFile 仓储边界，满足上下文快照批量写入需求。
 */
public interface ContextSelectedFileRepository {

    List<ContextSelectedFileRecord> createBatch(List<ContextSelectedFileRecord> selectedFiles);

    List<ContextSelectedFileRecord> findBySnapshotId(Long snapshotId);
}
