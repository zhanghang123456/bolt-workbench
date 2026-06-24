package com.bolt.workbench.backend.modules.chat.infrastructure.persistence.entity;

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
 * 会话主表持久化对象，对应 agent_conversation。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_conversation")
public class AgentConversationPo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("user_id")
    private String userId;
    @Column("tenant_id")
    private String tenantId;
    private String title;
    private String status;
    private String source;
    @Column("workspace_id")
    private Long workspaceId;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
    @Column("archived_at")
    private OffsetDateTime archivedAt;
    @Column("deleted_at")
    private OffsetDateTime deletedAt;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
}

