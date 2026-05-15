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
 * Provider 模型发现 snapshot 持久化对象，对应 agent_provider_model_cache。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_provider_model_cache")
public class AgentProviderModelCachePo {
    @Id(keyType = KeyType.None)
    private Long id;
    private String provider;
    @Column("cache_key")
    private String cacheKey;
    @Column(value = "models_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String modelsJson;
    private String status;
    @Column("credential_source")
    private String credentialSource;
    @Column("failure_code")
    private String failureCode;
    @Column("failure_message")
    private String failureMessage;
    @Column("expires_at")
    private OffsetDateTime expiresAt;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
}

