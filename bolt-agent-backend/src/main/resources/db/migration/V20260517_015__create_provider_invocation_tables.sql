-- 保存 Provider 调用最小审计事实；不存储 prompt、文件正文或任何凭据原文。
CREATE TABLE IF NOT EXISTS agent_provider_invocation (
    id BIGINT PRIMARY KEY,
    trace_id VARCHAR(128) NULL,
    run_id VARCHAR(128) NULL,
    conversation_id VARCHAR(128) NULL,
    use_case VARCHAR(64) NOT NULL,
    provider VARCHAR(64) NULL,
    model VARCHAR(256) NULL,
    status VARCHAR(32) NOT NULL,
    failure_category VARCHAR(64) NULL,
    error_code VARCHAR(128) NULL,
    error_message VARCHAR(1024) NULL,
    started_at TIMESTAMPTZ NOT NULL,
    finished_at TIMESTAMPTZ NOT NULL,
    latency_ms BIGINT NOT NULL DEFAULT 0,
    input_tokens INTEGER NULL,
    output_tokens INTEGER NULL,
    total_tokens INTEGER NULL,
    metadata_json JSONB NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_provider_invocation_trace
    ON agent_provider_invocation (trace_id, started_at);

CREATE INDEX IF NOT EXISTS idx_agent_provider_invocation_use_case_status
    ON agent_provider_invocation (use_case, status, failure_category);

CREATE INDEX IF NOT EXISTS idx_agent_provider_invocation_provider_model
    ON agent_provider_invocation (provider, model, started_at);
