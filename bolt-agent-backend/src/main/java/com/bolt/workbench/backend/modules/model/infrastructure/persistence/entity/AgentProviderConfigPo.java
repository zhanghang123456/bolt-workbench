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
 * Provider 配置持久化对象，对应 agent_provider_config。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_provider_config")
public class AgentProviderConfigPo {
    @Id(keyType = KeyType.None)
    private Long id;
    private String provider;
    @Column("base_url")
    private String baseUrl;
    private Boolean enabled;
    private String source;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
    @Column(value = "metadata_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String metadataJson;
}

