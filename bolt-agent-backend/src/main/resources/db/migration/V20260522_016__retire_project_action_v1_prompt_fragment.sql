-- 停用 chat.main.project-action.v1-fragment 相关的 prompt 绑定。
-- 保留模板版本记录，只调整 binding 状态。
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
