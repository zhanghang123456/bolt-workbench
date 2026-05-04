package com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity;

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
 * 上下文快照持久化对象，对应 agent_context_snapshot。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_context_snapshot")
public class AgentContextSnapshotPo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("run_id")
    private Long runId;
    @Column("conversation_id")
    private Long conversationId;
    @Column("summary_text")
    private String summaryText;
    @Column("context_buffer_text")
    private String contextBufferText;
    @Column("selected_file_count")
    private Integer selectedFileCount;
    @Column("total_file_count")
    private Integer totalFileCount;
    @Column("ignored_file_count")
    private Integer ignoredFileCount;
    @Column("locked_file_count")
    private Integer lockedFileCount;
    @Column("usage_json")
    private String usageJson;
    @Column("snapshot_json")
    private String snapshotJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
}

