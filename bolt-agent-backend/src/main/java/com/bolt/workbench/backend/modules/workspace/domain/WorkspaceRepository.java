package com.bolt.workbench.backend.modules.workspace.domain;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * Workspace 仓储边界，供应用层按 conversation/workspace 维度读取与更新元数据。
 */
public interface WorkspaceRepository {

    Workspace create(Workspace workspace);

    Optional<Workspace> findById(Long workspaceId);

    Optional<Workspace> findByConversationId(Long conversationId);

    void updateCurrentRevision(Long workspaceId, Long currentRevisionNo, OffsetDateTime updatedAt);
}
