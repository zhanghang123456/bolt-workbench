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
 * Prompt 模板身份持久化对象，对应 agent_prompt_template。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_prompt_template")
public class PromptTemplatePo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("template_key")
    private String templateKey;
    @Column("template_type")
    private String templateType;
    /**
     * 兼容 2.1 旧表的 NOT NULL type 列；新逻辑使用 templateType。
     */
    private String type;
    private String name;
    private String description;
    private String status;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
