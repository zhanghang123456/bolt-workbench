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
 * Prompt 模板主表持久化对象，对应 agent_prompt_template。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_prompt_template")
public class AgentPromptTemplatePo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("template_key")
    private String templateKey;
    private String name;
    private String type;
    private String status;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
    @Column("metadata_json")
    private String metadataJson;
}

