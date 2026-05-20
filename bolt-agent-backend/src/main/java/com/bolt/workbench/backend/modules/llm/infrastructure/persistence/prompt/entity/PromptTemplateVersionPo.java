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
 * Prompt 模板版本持久化对象，对应 agent_prompt_template_version。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_prompt_template_version")
public class PromptTemplateVersionPo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("template_id")
    private Long templateId;
    @Column("version_no")
    private Integer versionNo;
    /**
     * 兼容 2.1 旧表的 NOT NULL version 列；新逻辑以 versionNo/versionName 为准。
     */
    private Integer version;
    @Column("version_name")
    private String versionName;
    private String content;
    @Column("renderer_type")
    private String rendererType;
    @Column(value = "variable_schema", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String variableSchema;
    @Column(value = "output_contract", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String outputContract;
    @Column("content_hash")
    private String contentHash;
    private String status;
    @Column("change_note")
    private String changeNote;
    @Column("created_by")
    private String createdBy;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("published_at")
    private OffsetDateTime publishedAt;
    @Column("archived_at")
    private OffsetDateTime archivedAt;
}
