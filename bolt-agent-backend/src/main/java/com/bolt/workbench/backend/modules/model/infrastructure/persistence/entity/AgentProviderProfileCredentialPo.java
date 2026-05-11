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
 * Provider Profile 默认 credential 引用持久化对象，对应 agent_provider_profile_credential。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Table("agent_provider_profile_credential")
public class AgentProviderProfileCredentialPo {
    @Id(keyType = KeyType.None)
    private Long id;
    @Column("profile_id")
    private Long profileId;
    @Column("credential_ref_id")
    private String credentialRefId;
    @Column("credential_source")
    private String credentialSource;
    @Column("secret_hint")
    private String secretHint;
    private Boolean managed;
    private Boolean legacy;
    @Column("is_default")
    private Boolean defaultCredential;
    @Column(value = "attributes_json", typeHandler = PostgresJsonbStringTypeHandler.class)
    private String attributesJson;
    @Column("created_at")
    private OffsetDateTime createdAt;
    @Column("updated_at")
    private OffsetDateTime updatedAt;
    @Column("deleted_at")
    private OffsetDateTime deletedAt;
}
