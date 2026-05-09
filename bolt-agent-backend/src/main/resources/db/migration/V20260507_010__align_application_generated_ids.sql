-- Align existing schemas with application-generated Long IDs.
-- Initial migrations now create plain BIGINT primary keys. This idempotent migration
-- removes PostgreSQL identity generators from already-migrated development/test schemas.
ALTER TABLE IF EXISTS agent_conversation ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_message ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_chat_run ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_chat_run_usage ALTER COLUMN id DROP IDENTITY IF EXISTS;

ALTER TABLE IF EXISTS agent_context_snapshot ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_context_selected_file ALTER COLUMN id DROP IDENTITY IF EXISTS;

ALTER TABLE IF EXISTS agent_prompt_template ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_prompt_template_version ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_prompt_binding ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_prompt_render_snapshot ALTER COLUMN id DROP IDENTITY IF EXISTS;

ALTER TABLE IF EXISTS agent_provider_config ALTER COLUMN id DROP IDENTITY IF EXISTS;
ALTER TABLE IF EXISTS agent_provider_model_cache ALTER COLUMN id DROP IDENTITY IF EXISTS;
