CREATE TABLE IF NOT EXISTS agent_chat_tool_call_snapshot (
    id BIGINT PRIMARY KEY,
    run_id BIGINT NOT NULL,
    provider_invocation_id BIGINT,
    tool_call_id VARCHAR(128),
    tool_name VARCHAR(128) NOT NULL,
    arguments_hash VARCHAR(64),
    arguments_redacted_preview TEXT,
    validation_status VARCHAR(32) NOT NULL,
    validation_code VARCHAR(128),
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_agent_chat_tool_call_snapshot_run
    ON agent_chat_tool_call_snapshot (run_id, created_at);

CREATE INDEX IF NOT EXISTS idx_agent_chat_tool_call_snapshot_provider_invocation
    ON agent_chat_tool_call_snapshot (provider_invocation_id);
