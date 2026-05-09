package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity;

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
 * Prompt 渲染快照持久化对象，对应 agent_prompt_render_snapshot。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_prompt_render_snapshot")
public class PromptRenderSnapshotPo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("run_id")
    private String runId;
    @Column("conversation_id")
    private String conversationId;
    @Column("context_snapshot_id")
    private String contextSnapshotId;
    @Column("template_key")
    private String templateKey;
    @Column("template_type")
    private String templateType;
    @Column("template_id")
    private Long templateId;
    @Column("version_id")
    private Long versionId;
    @Column("version_name")
    private String versionName;
    private String provider;
    private String model;
    @Column("chat_mode")
    private String chatMode;
    @Column("content_hash")
    private String contentHash;
    @Column("rendered_content_hash")
    private String renderedContentHash;
    @Column(value = "variables_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String variablesJson;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
    @Column("rendered_content")
    private String renderedContent;
    @Column("created_at")
    private OffsetDateTime createdAt;
}
