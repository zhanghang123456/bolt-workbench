-- T03: Prompt 版本化表结构，补齐 template/version 字段并新增 binding/render_snapshot。
-- 不删除或改动 2.1-2.3 已有表，仅做 IF NOT EXISTS 增量建表/补列/补索引。
CREATE TABLE IF NOT EXISTS agent_prompt_template (
    id BIGINT PRIMARY KEY,
    template_key VARCHAR(128) NOT NULL,
    template_type VARCHAR(64) NULL,
    name VARCHAR(256) NOT NULL,
    description TEXT NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
    metadata_json JSONB NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE agent_prompt_template
    ADD COLUMN IF NOT EXISTS template_type VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS description TEXT NULL;

UPDATE agent_prompt_template
SET template_type = type
WHERE template_type IS NULL
  AND type IS NOT NULL;

ALTER TABLE agent_prompt_template
    ALTER COLUMN status SET DEFAULT 'ACTIVE';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_prompt_template_status'
    ) THEN
        ALTER TABLE agent_prompt_template
            ADD CONSTRAINT chk_agent_prompt_template_status
            CHECK (status IN ('ACTIVE', 'DISABLED', 'DELETED'));
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_prompt_template_template_key
    ON agent_prompt_template (template_key);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_template_template_type
    ON agent_prompt_template (template_type);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_template_status
    ON agent_prompt_template (status);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_template_updated_at
    ON agent_prompt_template (updated_at DESC);

CREATE TABLE IF NOT EXISTS agent_prompt_template_version (
    id BIGINT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    version_no INTEGER NULL,
    version_name VARCHAR(128) NULL,
    content TEXT NOT NULL,
    renderer_type VARCHAR(64) NOT NULL DEFAULT 'SIMPLE_PLACEHOLDER',
    variable_schema JSONB NULL,
    output_contract JSONB NULL,
    content_hash VARCHAR(128) NULL,
    status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    change_note VARCHAR(512) NULL,
    created_by VARCHAR(128) NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ NULL,
    archived_at TIMESTAMPTZ NULL,
    model_pattern VARCHAR(256) NULL,
    provider_pattern VARCHAR(256) NULL,
    chat_mode VARCHAR(64) NULL,
    is_default BOOLEAN NOT NULL DEFAULT FALSE
);

ALTER TABLE agent_prompt_template_version
    ADD COLUMN IF NOT EXISTS version_no INTEGER NULL,
    ADD COLUMN IF NOT EXISTS version_name VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS renderer_type VARCHAR(64) NOT NULL DEFAULT 'SIMPLE_PLACEHOLDER',
    ADD COLUMN IF NOT EXISTS variable_schema JSONB NULL,
    ADD COLUMN IF NOT EXISTS output_contract JSONB NULL,
    ADD COLUMN IF NOT EXISTS content_hash VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
    ADD COLUMN IF NOT EXISTS published_at TIMESTAMPTZ NULL,
    ADD COLUMN IF NOT EXISTS archived_at TIMESTAMPTZ NULL;

UPDATE agent_prompt_template_version
SET version_no = version
WHERE version_no IS NULL
  AND version IS NOT NULL;

UPDATE agent_prompt_template_version
SET version_name = 'v' || version_no
WHERE version_name IS NULL
  AND version_no IS NOT NULL;

ALTER TABLE agent_prompt_template_version
    ALTER COLUMN renderer_type SET DEFAULT 'SIMPLE_PLACEHOLDER',
    ALTER COLUMN status SET DEFAULT 'DRAFT';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'chk_agent_prompt_template_version_status'
    ) THEN
        ALTER TABLE agent_prompt_template_version
            ADD CONSTRAINT chk_agent_prompt_template_version_status
            CHECK (status IN ('DRAFT', 'PUBLISHED', 'ARCHIVED', 'DEPRECATED'));
    END IF;
END $$;

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_prompt_template_version_tid_ver
    ON agent_prompt_template_version (template_id, version_no)
    WHERE version_no IS NOT NULL;

CREATE UNIQUE INDEX IF NOT EXISTS uk_agent_prompt_template_version_tid_name
    ON agent_prompt_template_version (template_id, version_name)
    WHERE version_name IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_prompt_template_version_template_status
    ON agent_prompt_template_version (template_id, status);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_template_version_created_at
    ON agent_prompt_template_version (created_at DESC);

CREATE TABLE IF NOT EXISTS agent_prompt_binding (
    id BIGINT PRIMARY KEY,
    template_id BIGINT NOT NULL,
    version_id BIGINT NOT NULL,
    chat_mode VARCHAR(64) NULL,
    provider_pattern VARCHAR(256) NULL,
    model_pattern VARCHAR(256) NULL,
    locale VARCHAR(32) NULL,
    environment VARCHAR(64) NULL,
    feature_flag VARCHAR(128) NULL,
    priority INTEGER NOT NULL DEFAULT 0,
    rollout_percentage INTEGER NOT NULL DEFAULT 100,
    status VARCHAR(32) NOT NULL DEFAULT 'ENABLED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_agent_prompt_binding_status
        CHECK (status IN ('ENABLED', 'DISABLED')),
    CONSTRAINT chk_agent_prompt_binding_rollout
        CHECK (rollout_percentage >= 0 AND rollout_percentage <= 100)
);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_binding_template_status
    ON agent_prompt_binding (template_id, status);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_binding_version_id
    ON agent_prompt_binding (version_id);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_binding_resolution
    ON agent_prompt_binding (template_id, status, chat_mode, provider_pattern, model_pattern, locale, environment, priority DESC);

CREATE TABLE IF NOT EXISTS agent_prompt_render_snapshot (
    id BIGINT PRIMARY KEY,
    run_id VARCHAR(128) NULL,
    conversation_id VARCHAR(128) NULL,
    context_snapshot_id VARCHAR(128) NULL,
    template_key VARCHAR(128) NOT NULL,
    template_type VARCHAR(64) NOT NULL,
    template_id BIGINT NOT NULL,
    version_id BIGINT NOT NULL,
    version_name VARCHAR(128) NULL,
    provider VARCHAR(128) NULL,
    model VARCHAR(256) NULL,
    chat_mode VARCHAR(64) NULL,
    content_hash VARCHAR(128) NULL,
    rendered_content_hash VARCHAR(128) NULL,
    variables_json JSONB NULL,
    metadata_json JSONB NULL,
    rendered_content TEXT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_render_snapshot_run_id
    ON agent_prompt_render_snapshot (run_id);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_render_snapshot_conversation_id
    ON agent_prompt_render_snapshot (conversation_id);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_render_snapshot_template_key
    ON agent_prompt_render_snapshot (template_key);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_render_snapshot_version_id
    ON agent_prompt_render_snapshot (version_id);

CREATE INDEX IF NOT EXISTS idx_agent_prompt_render_snapshot_created_at
    ON agent_prompt_render_snapshot (created_at DESC);
