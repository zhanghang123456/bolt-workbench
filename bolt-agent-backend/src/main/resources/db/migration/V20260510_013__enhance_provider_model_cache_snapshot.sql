-- 将 agent_provider_model_cache 从 Redis-like 备份增强为动态模型发现 PG snapshot。
ALTER TABLE agent_provider_model_cache
    ALTER COLUMN expires_at DROP NOT NULL;

ALTER TABLE agent_provider_model_cache
    ADD COLUMN IF NOT EXISTS status VARCHAR(32) NOT NULL DEFAULT 'SUCCESS',
    ADD COLUMN IF NOT EXISTS credential_source VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS failure_code VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS failure_message VARCHAR(256) NULL;

CREATE INDEX IF NOT EXISTS idx_agent_provider_model_cache_status
    ON agent_provider_model_cache (status);
