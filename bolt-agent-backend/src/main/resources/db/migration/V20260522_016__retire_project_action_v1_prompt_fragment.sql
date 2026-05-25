-- ProjectAction v1 灰度提示已从 Chat 主 Prompt 拼装链路移除。
-- 历史数据库中已 seed 的模板只做逻辑退役，不物理删除 version，避免破坏审计与回滚事实。
UPDATE agent_prompt_binding binding
SET status = 'DISABLED',
    updated_at = CURRENT_TIMESTAMP
FROM agent_prompt_template template
WHERE binding.template_id = template.id
  AND template.template_key = 'chat.main.project-action.v1-fragment';

UPDATE agent_prompt_template_version version
SET status = 'DEPRECATED',
    archived_at = COALESCE(archived_at, CURRENT_TIMESTAMP)
FROM agent_prompt_template template
WHERE version.template_id = template.id
  AND template.template_key = 'chat.main.project-action.v1-fragment';

UPDATE agent_prompt_template
SET status = 'DELETED',
    updated_at = CURRENT_TIMESTAMP
WHERE template_key = 'chat.main.project-action.v1-fragment';
