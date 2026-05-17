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
 * Provider invocation 审计持久化对象，只映射数据库列，不向应用层暴露。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_provider_invocation")
public class AgentProviderInvocationPo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("trace_id")
    private String traceId;
    @Column("run_id")
    private String runId;
    @Column("conversation_id")
    private String conversationId;
    @Column("use_case")
    private String useCase;
    private String provider;
    private String model;
    private String status;
    @Column("failure_category")
    private String failureCategory;
    @Column("error_code")
    private String errorCode;
    @Column("error_message")
    private String errorMessage;
    @Column("started_at")
    private OffsetDateTime startedAt;
    @Column("finished_at")
    private OffsetDateTime finishedAt;
    @Column("latency_ms")
    private Long latencyMs;
    @Column("input_tokens")
    private Integer inputTokens;
    @Column("output_tokens")
    private Integer outputTokens;
    @Column("total_tokens")
    private Integer totalTokens;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
}
