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
 * Provider Profile 持久化对象，对应 agent_provider_profile。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_provider_profile")
public class AgentProviderProfilePo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("profile_key")
    private String profileKey;
    @Column("profile_name")
    private String profileName;
    private String provider;
    private String scope;
    @Column("scope_target_id")
    private String scopeTargetId;
    private Boolean enabled;
    @Column("base_url")
    private String baseUrl;
    @Column("default_model")
    private String defaultModel;
    @Column(value = "default_headers_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String defaultHeadersJson;
    @Column("local_runtime")
    private Boolean localRuntime;
    @Column("openai_compatible")
    private Boolean openaiCompatible;
    @Column(value = "timeout_policy_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String timeoutPolicyJson;
    @Column(value = "retry_policy_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String retryPolicyJson;
    @Column(value = "fallback_policy_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String fallbackPolicyJson;
    @Column("allow_dynamic_models")
    private Boolean allowDynamicModels;
    @Column("allow_fallback")
    private Boolean allowFallback;
    @Column("legacy_profile")
    private Boolean legacyProfile;
    @Column(value = "provider_options_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String providerOptionsJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
    @Column("deleted_at")
    private OffsetDateTime deletedAt;
}
