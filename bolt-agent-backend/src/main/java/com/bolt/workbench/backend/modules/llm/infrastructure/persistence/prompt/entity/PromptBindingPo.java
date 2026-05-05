package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity;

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
 * Prompt 版本选择绑定持久化对象，对应 agent_prompt_binding。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_prompt_binding")
public class PromptBindingPo {
    @Id(keyType = KeyType.Auto)
    private Long id;
    @Column("template_id")
    private Long templateId;
    @Column("version_id")
    private Long versionId;
    @Column("chat_mode")
    private String chatMode;
    @Column("provider_pattern")
    private String providerPattern;
    @Column("model_pattern")
    private String modelPattern;
    private String locale;
    private String environment;
    @Column("feature_flag")
    private String featureFlag;
    private Integer priority;
    @Column("rollout_percentage")
    private Integer rolloutPercentage;
    private String status;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}
