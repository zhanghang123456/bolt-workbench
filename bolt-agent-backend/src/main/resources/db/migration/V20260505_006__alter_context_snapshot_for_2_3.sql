-- T07: 对齐 C-CONTEXT-STORAGE 的快照主表字段，保留旧数据并增强可查询能力。
ALTER TABLE agent_context_snapshot
    ADD COLUMN IF NOT EXISTS request_message_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS assistant_message_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS provider VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS model VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS chat_mode VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS status VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS context_buffer_stored BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS context_buffer_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS candidate_file_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS included_file_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS summary_char_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS context_char_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS estimated_input_tokens INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS messages_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS workspace_index_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS locked_files_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS ignored_paths_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS model_selection_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS runtime_options_hash VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS input_fingerprint VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS summary_prompt_template_id VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS summary_prompt_template_version VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS selector_prompt_template_id VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS selector_prompt_template_version VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS context_policy_version VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS summary_latency_ms BIGINT NULL,
    ADD COLUMN IF NOT EXISTS file_index_latency_ms BIGINT NULL,
    ADD COLUMN IF NOT EXISTS file_selection_latency_ms BIGINT NULL,
    ADD COLUMN IF NOT EXISTS render_latency_ms BIGINT NULL,
    ADD COLUMN IF NOT EXISTS total_latency_ms BIGINT NULL,
    ADD COLUMN IF NOT EXISTS trace_json JSONB NULL,
    ADD COLUMN IF NOT EXISTS metadata_json JSONB NULL,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP;

UPDATE agent_context_snapshot
SET context_buffer_stored = context_buffer_text IS NOT NULL
WHERE context_buffer_stored = FALSE;

UPDATE agent_context_snapshot
SET metadata_json = snapshot_json
WHERE metadata_json IS NULL
  AND snapshot_json IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_context_snapshot_input_fingerprint
    ON agent_context_snapshot (input_fingerprint);

CREATE INDEX IF NOT EXISTS idx_agent_context_snapshot_updated_at
    ON agent_context_snapshot (updated_at DESC);
