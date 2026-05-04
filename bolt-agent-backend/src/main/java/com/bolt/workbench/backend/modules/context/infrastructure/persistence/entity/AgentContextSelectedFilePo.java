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
 * 快照选中文件持久化对象，对应 agent_context_selected_file。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_context_selected_file")
public class AgentContextSelectedFilePo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("snapshot_id")
    private Long snapshotId;
    private String path;
    @Column("file_type")
    private String fileType;
    private String reason;
    @Column("char_count")
    private Integer charCount;
    @Column("token_estimate")
    private Integer tokenEstimate;
    @Column("content_hash")
    private String contentHash;
    @Column("created_at")
    private OffsetDateTime createdAt;
}

