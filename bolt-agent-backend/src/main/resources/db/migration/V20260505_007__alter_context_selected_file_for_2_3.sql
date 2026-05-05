-- T07: 对齐 C-CONTEXT-STORAGE 的选中文件表字段，默认不保存正文，只保存选择事实和元数据。
ALTER TABLE agent_context_selected_file
    ADD COLUMN IF NOT EXISTS run_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS conversation_id BIGINT NULL,
    ADD COLUMN IF NOT EXISTS normalized_path TEXT NULL,
    ADD COLUMN IF NOT EXISTS mime_type VARCHAR(128) NULL,
    ADD COLUMN IF NOT EXISTS selection_source VARCHAR(64) NULL,
    ADD COLUMN IF NOT EXISTS selection_rank INTEGER NULL,
    ADD COLUMN IF NOT EXISTS selected BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS included BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS truncated BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS truncation_reason VARCHAR(256) NULL,
    ADD COLUMN IF NOT EXISTS estimated_tokens INTEGER NULL,
    ADD COLUMN IF NOT EXISTS metadata_json JSONB NULL;

UPDATE agent_context_selected_file
SET normalized_path = path
WHERE normalized_path IS NULL;

UPDATE agent_context_selected_file
SET estimated_tokens = token_estimate
WHERE estimated_tokens IS NULL
  AND token_estimate IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_context_selected_file_run_id
    ON agent_context_selected_file (run_id);

CREATE INDEX IF NOT EXISTS idx_agent_context_selected_file_conversation_id
    ON agent_context_selected_file (conversation_id);
