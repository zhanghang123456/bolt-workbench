package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.entity;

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
public class AgentPromptTemplateVersionPo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("template_id")
    private Long templateId;
    private Integer version;
    private String content;
    @Column("model_pattern")
    private String modelPattern;
    @Column("provider_pattern")
    private String providerPattern;
    @Column("chat_mode")
    private String chatMode;
    @Column("is_default")
    private Boolean defaultVersion;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("created_by")
    private String createdBy;
    @Column("change_note")
    private String changeNote;
}

