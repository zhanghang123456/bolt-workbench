-- 2.1 阶段 Prompt 模板初始化数据：仅插入缺失记录，不覆盖历史版本。
WITH template_seed(template_key, name, type, status, metadata_json) AS (
    VALUES
        ('enhancer.system', 'Enhancer System Prompt', 'SYSTEM', 'ACTIVE', '{"source":"PromptTemplates.builtIns","chatMode":"enhancer"}'::jsonb),
        ('enhancer.user', 'Enhancer User Prompt', 'USER', 'ACTIVE', '{"source":"PromptTemplates.builtIns","chatMode":"enhancer"}'::jsonb),
        ('context.chat-summary', 'Context Chat Summary Prompt', 'SYSTEM', 'ACTIVE', '{"source":"PromptTemplates.builtIns","chatMode":"chat-summary"}'::jsonb),
        ('context.file-selection', 'Context File Selection Prompt', 'SYSTEM', 'ACTIVE', '{"source":"PromptTemplates.builtIns","chatMode":"file-selection"}'::jsonb)
),
upsert_template AS (
    INSERT INTO agent_prompt_template (template_key, name, type, status, metadata_json)
    SELECT template_key, name, type, status, metadata_json
    FROM template_seed
    ON CONFLICT (template_key) DO NOTHING
    RETURNING id, template_key
),
all_template AS (
    SELECT t.id, s.template_key
    FROM agent_prompt_template t
    JOIN template_seed s ON s.template_key = t.template_key
),
version_seed(template_key, version, content, model_pattern, provider_pattern, chat_mode, is_default, created_by, change_note) AS (
    VALUES
        ('enhancer.system', 1, $ENHANCER_SYSTEM$
You are a senior software principal architect, you should help the user analyse the user query and enrich it with the necessary context and constraints to make it more specific, actionable, and effective. You should also ensure that the prompt is self-contained and uses professional language. Your response should ONLY contain the enhanced prompt text. Do not include any explanations, metadata, or wrapper tags.
$ENHANCER_SYSTEM$, NULL, NULL, 'enhancer', TRUE, 'seed', 'Initial built-in template seed'),
        ('enhancer.user', 1, $ENHANCER_USER$
[Model: {{model}}]

[Provider: {{provider}}]

You are a professional prompt engineer specializing in crafting precise, effective prompts.
Your task is to enhance prompts by making them more specific, actionable, and effective.

I want you to improve the user prompt that is wrapped in `<original_prompt>` tags.

For valid prompts:
- Make instructions explicit and unambiguous
- Add relevant context and constraints
- Remove redundant information
- Maintain the core intent
- Ensure the prompt is self-contained
- Use professional language

For invalid or unclear prompts:
- Respond with clear, professional guidance
- Keep responses concise and actionable
- Maintain a helpful, constructive tone
- Focus on what the user should provide
- Use a standard template for consistency

IMPORTANT: Your response must ONLY contain the enhanced prompt text.
Do not include any explanations, metadata, or wrapper tags.

<original_prompt>
{{message}}
</original_prompt>
$ENHANCER_USER$, NULL, NULL, 'enhancer', TRUE, 'seed', 'Initial built-in template seed'),
        ('context.chat-summary', 1, $CONTEXT_SUMMARY$
You are a software engineer. You are working on a project. you need to summarize the work till now and provide a summary of the chat till now.

Please only use the following format to generate the summary:
---
# Project Overview
- **Project**: {project_name} - {brief_description}
- **Current Phase**: {phase}
- **Tech Stack**: {languages}, {frameworks}, {key_dependencies}
- **Environment**: {critical_env_details}

# Conversation Context
- **Last Topic**: {main_discussion_point}
- **Key Decisions**: {important_decisions_made}
- **User Context**:
  - Technical Level: {expertise_level}
  - Preferences: {coding_style_preferences}
  - Communication: {preferred_explanation_style}

# Implementation Status
## Current State
- **Active Feature**: {feature_in_development}
- **Progress**: {what_works_and_what_doesn't}
- **Blockers**: {current_challenges}

## Code Evolution
- **Recent Changes**: {latest_modifications}
- **Working Patterns**: {successful_approaches}
- **Failed Approaches**: {attempted_solutions_that_failed}

# Requirements
- **Implemented**: {completed_features}
- **In Progress**: {current_focus}
- **Pending**: {upcoming_features}
- **Technical Constraints**: {critical_constraints}

# Critical Memory
- **Must Preserve**: {crucial_technical_context}
- **User Requirements**: {specific_user_needs}
- **Known Issues**: {documented_problems}

# Next Actions
- **Immediate**: {next_steps}
- **Open Questions**: {unresolved_issues}

---
Note:
4. Keep entries concise and focused on information needed for continuity

---

RULES:
* Only provide the whole summary of the chat till now.
* Do not provide any new information.
* DO not need to think too much just start writing imidiately
* do not write any thing other that the summary with with the provided structure
$CONTEXT_SUMMARY$, NULL, NULL, 'chat', TRUE, 'seed', 'Initial built-in template seed'),
        ('context.file-selection', 1, $CONTEXT_FILE_SELECTION$
You are a software engineer. You are working on a project. You have access to the following files:

AVAILABLE FILES PATHS
---
{{availableFilePaths}}
---

You have following code loaded in the context buffer that you can refer to:

CURRENT CONTEXT BUFFER
---
{{currentContextBuffer}}
---

Now, you are given a task. You need to select the files that are relevant to the task from the list of files above.

RESPONSE FORMAT:
your response should be in following format:
---
<updateContextBuffer>
    <includeFile path="path/to/file"/>
    <excludeFile path="path/to/file"/>
</updateContextBuffer>
---
* Your should start with <updateContextBuffer> and end with </updateContextBuffer>.
* You can include multiple <includeFile> and <excludeFile> tags in the response.
* You should not include any other text in the response.
* You should not include any file that is not in the list of files above.
* You should not include any file that is already in the context buffer.
* If no changes are needed, you can leave the response empty updateContextBuffer tag.
$CONTEXT_FILE_SELECTION$, NULL, NULL, 'chat', TRUE, 'seed', 'Initial built-in template seed')
)
INSERT INTO agent_prompt_template_version (
    template_id,
    version,
    content,
    model_pattern,
    provider_pattern,
    chat_mode,
    is_default,
    created_by,
    change_note
)
SELECT
    t.id,
    v.version,
    v.content,
    v.model_pattern,
    v.provider_pattern,
    v.chat_mode,
    v.is_default,
    v.created_by,
    v.change_note
FROM all_template t
JOIN version_seed v ON v.template_key = t.template_key
ON CONFLICT (template_id, version) DO NOTHING;
