-- 模型能力目录与人工 Override 属于长期事实存储，职责独立于 provider 配置与动态缓存。
-- 因此这里新增专属表，而不是复用 agent_provider_config / agent_provider_model_cache。
CREATE TABLE IF NOT EXISTS agent_model_catalog (
    id BIGINT PRIMARY KEY,
    provider VARCHAR(64) NOT NULL,
    model VARCHAR(256) NOT NULL,
    streaming VARCHAR(32) NULL,
    tool_calling VARCHAR(32) NULL,
    structured_output VARCHAR(32) NULL,
    json_mode VARCHAR(32) NULL,
    vision VARCHAR(32) NULL,
    image_input VARCHAR(32) NULL,
    image_output VARCHAR(32) NULL,
    reasoning VARCHAR(32) NULL,
    embeddings VARCHAR(32) NULL,
    rerank VARCHAR(32) NULL,
    context_window INTEGER NULL,
    max_output_tokens INTEGER NULL,
    coding_recommended BOOLEAN NULL,
    coding_confidence VARCHAR(32) NULL,
    coding_rationale VARCHAR(512) NULL,
    lifecycle_status VARCHAR(32) NULL,
    capability_confidence VARCHAR(32) NULL,
    capability_source VARCHAR(32) NULL,
    supported_task_types_json JSONB NULL,
    input_modalities_json JSONB NULL,
    output_modalities_json JSONB NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMPTZ NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_model_catalog_provider_model_active
    ON agent_model_catalog (provider, model)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_model_catalog_provider
    ON agent_model_catalog (provider);

CREATE INDEX IF NOT EXISTS idx_agent_model_catalog_deleted_at
    ON agent_model_catalog (deleted_at);

CREATE TABLE IF NOT EXISTS agent_model_capability_override (
    id BIGINT PRIMARY KEY,
    provider VARCHAR(64) NOT NULL,
    model VARCHAR(256) NOT NULL,
    streaming VARCHAR(32) NULL,
    tool_calling VARCHAR(32) NULL,
    structured_output VARCHAR(32) NULL,
    json_mode VARCHAR(32) NULL,
    vision VARCHAR(32) NULL,
    image_input VARCHAR(32) NULL,
    image_output VARCHAR(32) NULL,
    reasoning VARCHAR(32) NULL,
    embeddings VARCHAR(32) NULL,
    rerank VARCHAR(32) NULL,
    context_window INTEGER NULL,
    max_output_tokens INTEGER NULL,
    coding_recommended BOOLEAN NULL,
    coding_confidence VARCHAR(32) NULL,
    coding_rationale VARCHAR(512) NULL,
    lifecycle_status VARCHAR(32) NULL,
    capability_confidence VARCHAR(32) NULL,
    capability_source VARCHAR(32) NULL,
    supported_task_types_json JSONB NULL,
    input_modalities_json JSONB NULL,
    output_modalities_json JSONB NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted_at TIMESTAMPTZ NULL
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_model_capability_override_provider_model_active
    ON agent_model_capability_override (provider, model)
    WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_agent_model_capability_override_provider
    ON agent_model_capability_override (provider);

CREATE INDEX IF NOT EXISTS idx_agent_model_capability_override_deleted_at
    ON agent_model_capability_override (deleted_at);
