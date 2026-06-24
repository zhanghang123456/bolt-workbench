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
 * Workspace revision 持久化对象，对应 agent_workspace_revision。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_workspace_revision")
public class AgentWorkspaceRevisionPo {

    @Id(keyType = KeyType.None)
    private Long id;

    @Column("workspace_id")
    private Long workspaceId;

    @Column("revision_no")
    private Long revisionNo;

    @Column(value = "summary_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String summaryJson;

    @Column("created_at")
    private OffsetDateTime createdAt;
}
