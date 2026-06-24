package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.workspace.domain.Workspace;
import com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.entity.AgentWorkspacePo;
import org.springframework.stereotype.Component;

/**
 * Workspace 领域对象与持久化对象转换器。
 */
@Component
public class WorkspacePersistenceConverter {

    private final JsonColumnMapper jsonColumnMapper;

    public WorkspacePersistenceConverter(JsonColumnMapper jsonColumnMapper) {
        this.jsonColumnMapper = jsonColumnMapper;
    }

    public AgentWorkspacePo toPo(Workspace workspace) {
        return AgentWorkspacePo.builder()
                .id(workspace.getId())
                .conversationId(workspace.getConversationId())
                .currentRevisionNo(workspace.getCurrentRevisionNo())
                .metadataJson(jsonColumnMapper.toJson(workspace.getMetadata()))
                .createdAt(workspace.getCreatedAt())
                .updatedAt(workspace.getUpdatedAt())
                .build();
    }

    public Workspace toDomain(AgentWorkspacePo po) {
        return Workspace.builder()
                .id(po.getId())
                .conversationId(po.getConversationId())
                .currentRevisionNo(po.getCurrentRevisionNo())
                .metadata(jsonColumnMapper.toMap(po.getMetadataJson()))
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }
}
