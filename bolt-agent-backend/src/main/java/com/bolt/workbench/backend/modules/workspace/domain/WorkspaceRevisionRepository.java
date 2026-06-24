package com.bolt.workbench.backend.modules.workspace.domain;

import java.util.Optional;

/**
 * Workspace revision 仓储边界，供保存/恢复链路读取版本摘要。
 */
public interface WorkspaceRevisionRepository {

    WorkspaceRevision create(WorkspaceRevision workspaceRevision);

    Optional<WorkspaceRevision> findLatestByWorkspaceId(Long workspaceId);

    Optional<WorkspaceRevision> findByWorkspaceIdAndRevisionNo(Long workspaceId, Long revisionNo);
}
