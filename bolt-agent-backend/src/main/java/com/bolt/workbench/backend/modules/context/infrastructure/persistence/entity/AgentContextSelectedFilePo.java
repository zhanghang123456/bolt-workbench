package com.bolt.workbench.backend.modules.context.infrastructure.persistence.entity;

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
 * 快照选中文件持久化对象，对应 agent_context_selected_file。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_context_selected_file")
public class AgentContextSelectedFilePo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("snapshot_id")
    private Long snapshotId;
    @Column("run_id")
    private Long runId;
    @Column("conversation_id")
    private Long conversationId;
    private String path;
    @Column("normalized_path")
    private String normalizedPath;
    @Column("file_type")
    private String fileType;
    @Column("mime_type")
    private String mimeType;
    @Column("selection_source")
    private String selectionSource;
    @Column("selection_rank")
    private Integer selectionRank;
    private String reason;
    private Boolean selected;
    private Boolean included;
    private Boolean truncated;
    @Column("truncation_reason")
    private String truncationReason;
    @Column("char_count")
    private Integer charCount;
    @Column("estimated_tokens")
    private Integer estimatedTokens;
    @Column("content_hash")
    private String contentHash;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
}
