-- Provider Runtime Profile 持久化结构，供 T07 查询候选与 system fallback 使用。
-- 仅保存 profile/credential 引用事实，不落明文 credential。

CREATE TABLE IF NOT EXISTS agent_provider_profile (
    id BIGINT PRIMARY KEY,
    profile_key VARCHAR(160) NOT NULL,
    profile_name VARCHAR(128) NOT NULL,
    provider VARCHAR(64) NOT NULL,
    scope VARCHAR(32) NOT NULL,
    scope_target_id VARCHAR(128) NULL,
    enabled BOOLEAN NOT NULL DEFAULT TRUE,
    base_url VARCHAR(1024) NULL,
    default_model VARCHAR(256) NULL,
    default_headers_json JSONB NULL,
    local_runtime BOOLEAN NOT NULL DEFAULT FALSE,
    openai_compatible BOOLEAN NOT NULL DEFAULT FALSE,
    timeout_policy_json JSONB NULL,
    retry_policy_json JSONB NULL,
    fallback_policy_json JSONB NULL,
    allow_dynamic_models BOOLEAN NULL,
    allow_fallback BOOLEAN NULL,
    legacy_profile BOOLEAN NOT NULL DEFAULT FALSE,
    provider_options_json JSONB NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMPTZ NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_provider_profile_profile_key
    ON agent_provider_profile (profile_key);

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_provider_profile_scope_provider_name_active
    ON agent_provider_profile (
        scope,
        COALESCE(scope_target_id, '__SYSTEM__'),
        provider,
        profile_name
    )
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_provider_profile_scope_provider_active
    ON agent_provider_profile (scope, scope_target_id, provider, enabled)
    WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS agent_provider_profile_credential (
    id BIGINT PRIMARY KEY,
    profile_id BIGINT NOT NULL,
    credential_ref_id VARCHAR(160) NOT NULL,
    credential_source VARCHAR(64) NULL,
    secret_hint VARCHAR(128) NULL,
    managed BOOLEAN NOT NULL DEFAULT FALSE,
    legacy BOOLEAN NOT NULL DEFAULT FALSE,
    is_default BOOLEAN NOT NULL DEFAULT TRUE,
    attributes_json JSONB NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMPTZ NULL,
    CONSTRAINT fk_agent_provider_profile_credential_profile
        FOREIGN KEY (profile_id) REFERENCES agent_provider_profile (id)
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_provider_profile_credential_default_active
    ON agent_provider_profile_credential (profile_id)
    WHERE deleted_at IS NULL AND is_default = TRUE;

CREATE INDEX IF NOT EXISTS idx_agent_provider_profile_credential_ref
    ON agent_provider_profile_credential (credential_ref_id)
    WHERE deleted_at IS NULL;
