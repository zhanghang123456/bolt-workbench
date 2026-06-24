package com.bolt.workbench.backend.modules.workspace.infrastructure.persistence.entity;

import com.bolt.workbench.backend.infrastructure.persistence.json.PostgresJsonbStringTypeHandler;
import com.mybatisflex.annotation.Column;
import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.KeyType;
import com.mybatisflex.annotation.Table;
import java.time.OffsetDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Workspace 主表持久化对象，对应 agent_workspace。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_workspace")
public class AgentWorkspacePo {

    @Id(keyType = KeyType.None)
    private Long id;

    @Column("conversation_id")
    private Long conversationId;

    @Column("current_revision_no")
    private Long currentRevisionNo;

    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;

    @Column("created_at")
    private OffsetDateTime createdAt;

    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
