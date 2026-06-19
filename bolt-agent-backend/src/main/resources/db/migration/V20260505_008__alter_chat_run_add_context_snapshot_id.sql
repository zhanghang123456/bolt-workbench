-- 为 ChatRun 增加 ContextSnapshot 关联列。
ALTER TABLE agent_chat_run
    ADD COLUMN IF NOT EXISTS context_snapshot_id BIGINT NULL;

CREATE INDEX IF NOT EXISTS idx_agent_chat_run_context_snapshot_id
    ON agent_chat_run (context_snapshot_id);
