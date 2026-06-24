package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.repository;

import com.bolt.workbench.backend.infrastructure.persistence.id.IdGenerator;
import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.workspace.domain.Workspace;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRepository;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.converter.WorkspacePersistenceConverter;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.entity.AgentWorkspacePo;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.mapper.AgentWorkspaceMapper;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.table.AgentWorkspaceTableDef;
import com.mybatisflex.core.query.QueryWrapper;
import java.time.OffsetDateTime;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

/**
 * Workspace 的 MyBatis-Flex 仓储实现。
 */
@Repository
@RequiredArgsConstructor
public class MyBatisWorkspaceRepository implements WorkspaceRepository {

    private final AgentWorkspaceMapper workspaceMapper;
    private final WorkspacePersistenceConverter converter;
    private final IdGenerator idGenerator;
    private final DbTimeProvider dbTimeProvider;

    @Override
    public Workspace create(Workspace workspace) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            Workspace safeWorkspace = Workspace.builder()
                    .id(workspace.getId() == null ? idGenerator.nextId() : workspace.getId())
                    .conversationId(workspace.getConversationId())
                    .currentRevisionNo(workspace.getCurrentRevisionNo() == null ? 0L : workspace.getCurrentRevisionNo())
                    .metadata(workspace.getMetadata())
                    .createdAt(workspace.getCreatedAt() == null ? now : workspace.getCreatedAt())
                    .updatedAt(workspace.getUpdatedAt() == null ? now : workspace.getUpdatedAt())
                    .build();
            AgentWorkspacePo po = converter.toPo(safeWorkspace);
            workspaceMapper.insert(po);
            return converter.toDomain(po);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to create workspace", ex);
        }
    }

    @Override
    public Optional<Workspace> findById(Long workspaceId) {
        try {
            AgentWorkspacePo po = workspaceMapper.selectOneById(workspaceId);
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load workspace", ex);
        }
    }

    @Override
    public Optional<Workspace> findByConversationId(Long conversationId) {
        try {
            AgentWorkspacePo po = workspaceMapper.selectOneByQuery(QueryWrapper.create()
                    .from(AgentWorkspaceTableDef.TABLE)
                    .where(AgentWorkspaceTableDef.CONVERSATION_ID + " = ?", conversationId)
                    .limit(1));
            return Optional.ofNullable(po).map(converter::toDomain);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to load workspace by conversation id", ex);
        }
    }

    @Override
    public void updateCurrentRevision(Long workspaceId, Long currentRevisionNo, OffsetDateTime updatedAt) {
        try {
            AgentWorkspacePo po = workspaceMapper.selectOneById(workspaceId);
            if (po == null) {
                throw new PersistenceInfrastructureException("Workspace not found: " + workspaceId, null);
            }
            po.setCurrentRevisionNo(currentRevisionNo);
            po.setUpdatedAt(updatedAt == null ? dbTimeProvider.now() : updatedAt);
            workspaceMapper.update(po);
        } catch (PersistenceInfrastructureException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to update workspace revision", ex);
        }
    }
}
