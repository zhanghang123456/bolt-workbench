/*
  # Cleanup retired LangChain4j streamline runtime artifacts

  1. Context cleanup
     - drop `agent_context_selected_file`
     - drop `agent_context_snapshot`
     - remove `agent_chat_run.context_snapshot_id`

  2. Prompt runtime cleanup
     - drop `agent_prompt_render_snapshot`
     - drop `agent_prompt_binding`
     - drop `agent_prompt_template_version`
     - drop `agent_prompt_template`

  3. Provider runtime cleanup
     - drop `agent_provider_profile_credential`
     - drop `agent_provider_profile`
     - drop `agent_provider_model_cache`
     - drop `agent_chat_tool_call_snapshot`

  4. Notes
     - historical migrations stay untouched
     - provider invocation / conversation / message / run / usage tables are retained
*/

DROP INDEX IF EXISTS idx_agent_chat_run_context_snapshot_id;

ALTER TABLE IF EXISTS agent_chat_run
    DROP COLUMN IF EXISTS context_snapshot_id;

DROP TABLE IF EXISTS agent_context_selected_file;
DROP TABLE IF EXISTS agent_context_snapshot;

DROP TABLE IF EXISTS agent_prompt_render_snapshot;
DROP TABLE IF EXISTS agent_prompt_binding;
DROP TABLE IF EXISTS agent_prompt_template_version;
DROP TABLE IF EXISTS agent_prompt_template;

DROP TABLE IF EXISTS agent_provider_profile_credential;
DROP TABLE IF EXISTS agent_provider_profile;
DROP TABLE IF EXISTS agent_provider_model_cache;

DROP TABLE IF EXISTS agent_chat_tool_call_snapshot;
