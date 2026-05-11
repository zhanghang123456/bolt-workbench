package com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity;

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
 * 模型能力 Override 持久化对象，对应 agent_model_capability_override。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_model_capability_override")
public class AgentModelCapabilityOverridePo {
    @Id(keyType = KeyType.None)
    private Long id;
    private String provider;
    private String model;
    private String streaming;
    @Column("tool_calling")
    private String toolCalling;
    @Column("structured_output")
    private String structuredOutput;
    @Column("json_mode")
    private String jsonMode;
    private String vision;
    @Column("image_input")
    private String imageInput;
    @Column("image_output")
    private String imageOutput;
    private String reasoning;
    private String embeddings;
    private String rerank;
    @Column("context_window")
    private Integer contextWindow;
    @Column("max_output_tokens")
    private Integer maxOutputTokens;
    @Column("coding_recommended")
    private Boolean codingRecommended;
    @Column("coding_confidence")
    private String codingConfidence;
    @Column("coding_rationale")
    private String codingRationale;
    @Column("lifecycle_status")
    private String lifecycleStatus;
    @Column("capability_confidence")
    private String capabilityConfidence;
    @Column("capability_source")
    private String capabilitySource;
    @Column(value = "supported_task_types_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String supportedTaskTypesJson;
    @Column(value = "input_modalities_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String inputModalitiesJson;
    @Column(value = "output_modalities_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String outputModalitiesJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
    @Column("deleted_at")
    private OffsetDateTime deletedAt;
}
