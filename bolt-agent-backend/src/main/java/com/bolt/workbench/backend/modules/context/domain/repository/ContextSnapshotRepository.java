package com.bolt.workbench.backend.modules.context.domain.repository;

import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotRecord;
import java.util.Optional;

/**
 * ContextSnapshot 仓储边界，确保上游不依赖 Mapper/PO 细节。
 */
public interface ContextSnapshotRepository {

    ContextSnapshotRecord create(ContextSnapshotRecord snapshotRecord);

    Optional<ContextSnapshotRecord> findById(Long snapshotId);
}

