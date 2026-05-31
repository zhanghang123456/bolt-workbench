ALTER TABLE agent_chat_run
    DROP COLUMN IF EXISTS mode;

ALTER TABLE agent_context_snapshot
    DROP COLUMN IF EXISTS chat_mode;

ALTER TABLE agent_prompt_binding
    DROP COLUMN IF EXISTS chat_mode;

ALTER TABLE agent_prompt_render_snapshot
    DROP COLUMN IF EXISTS chat_mode;

DROP INDEX IF EXISTS idx_agent_prompt_binding_lookup;

CREATE INDEX IF NOT EXISTS idx_agent_prompt_binding_lookup
    ON agent_prompt_binding (template_id, status, provider_pattern, model_pattern, locale, environment, priority DESC);
