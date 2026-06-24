package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.workspace.domain.WorkspaceRevision;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.entity.AgentWorkspaceRevisionPo;
import org.springframework.stereotype.Component;

/**
 * Workspace revision 领域对象与持久化对象转换器。
 */
@Component
public class WorkspaceRevisionPersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public WorkspaceRevisionPersistenceConverter(JsonColumnMapper jsonColumnMapper) {
        this.jsonColumnMapper = jsonColumnMapper;
    }

    public AgentWorkspaceRevisionPo toPo(WorkspaceRevision revision) {
        return AgentWorkspaceRevisionPo.builder()
                .id(revision.getId())
                .workspaceId(revision.getWorkspaceId())
                .revisionNo(revision.getRevisionNo())
                .summaryJson(jsonColumnMapper.toJson(revision.getSummary()))
                .createdAt(revision.getCreatedAt())
                .build();
    }

    public WorkspaceRevision toDomain(AgentWorkspaceRevisionPo po) {
        return WorkspaceRevision.builder()
                .id(po.getId())
                .workspaceId(po.getWorkspaceId())
                .revisionNo(po.getRevisionNo())
                .summary(jsonColumnMapper.toMap(po.getSummaryJson()))
                .createdAt(po.getCreatedAt())
                .build();
    }
}
