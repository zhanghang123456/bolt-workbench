package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevision;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevisionRepository;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.converter.WorkspaceRevisionPersistenceConverter;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.entity.AgentWorkspaceRevisionPo;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.mapper.AgentWorkspaceRevisionMapper;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.table.AgentWorkspaceRevisionTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * Workspace revision 的 MyBatis-Flex 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisWorkspaceRevisionRepository implements WorkspaceRevisionRepository {

    private final AgentWorkspaceRevisionMapper revisionMapper;
    private final WorkspaceRevisionPersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public WorkspaceRevision create(WorkspaceRevision workspaceRevision) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            WorkspaceRevision safeRevision = WorkspaceRevision.builder()
                    .id(workspaceRevision.getId() == null ? idGenerator.nextId() : workspaceRevision.getId())
                    .workspaceId(workspaceRevision.getWorkspaceId())
                    .revisionNo(workspaceRevision.getRevisionNo())
                    .summary(workspaceRevision.getSummary())
                    .createdAt(workspaceRevision.getCreatedAt() == null ? now : workspaceRevision.getCreatedAt())
                    .build();
            AgentWorkspaceRevisionPo po = converter.toPo(safeRevision);
            revisionMapper.insert(po);
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create workspace revision", ex);
        }
    }

    @Override
    public Optional<WorkspaceRevision> findLatestByWorkspaceId(Long workspaceId) {
        try {
            AgentWorkspaceRevisionPo po = revisionMapper.selectOneByQuery(QueryWrapper.create()
                    .from(AgentWorkspaceRevisionTableDef.TABLE)
                    .where(AgentWorkspaceRevisionTableDef.WORKSPACE_ID + " = ?", workspaceId)
                    .orderBy(AgentWorkspaceRevisionTableDef.REVISION_NO + " DESC")
                    .limit(1));
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load latest workspace revision", ex);
        }
    }

    @Override
    public Optional<WorkspaceRevision> findByWorkspaceIdAndRevisionNo(Long workspaceId, Long revisionNo) {
        try {
            AgentWorkspaceRevisionPo po = revisionMapper.selectOneByQuery(QueryWrapper.create()
                    .from(AgentWorkspaceRevisionTableDef.TABLE)
                    .where(AgentWorkspaceRevisionTableDef.WORKSPACE_ID + " = ?", workspaceId)
                    .and(AgentWorkspaceRevisionTableDef.REVISION_NO + " = ?", revisionNo)
                    .limit(1));
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load workspace revision", ex);
        }
    }
}
