package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 固化阶段 1.3 所需模板，确保 prompt 不再散落在调用方。
 */
public final class PromptTemplates {

    public static final PromptTemplateId ENHANCER_SYSTEM_ID = PromptTemplateId.of("enhancer.system");
    public static final PromptTemplateId ENHANCER_USER_ID = PromptTemplateId.of("enhancer.user");
    public static final PromptTemplateId CHAT_MAIN_SYSTEM_ID = PromptTemplateId.of("chat.main.system");
    public static final PromptTemplateId PROMPT_ENHANCER_ID = PromptTemplateId.of("llm.prompt-enhancer");
    public static final PromptTemplateId LLM_DIRECT_CALL_ID = PromptTemplateId.of("llm.direct-call");
    /**
     * ProjectAction v1 协议灰度增量段模板 id。
     * 内容来源于 T06 第一阶段冻结的提示文案，统一进入 prompt 版本化注册表，便于后续 hash/快照追溯。
     */
    public static final PromptTemplateId PROJECT_ACTION_V1_FRAGMENT_ID =
            PromptTemplateId.of("chat.main.project-action.v1-fragment");
    /**
     * ProjectAction Repair 提示增量段模板 id。
     * 与 v1 增量段独立注册，避免修改时影响主增量段 hash。
     */
    public static final PromptTemplateId PROJECT_ACTION_REPAIR_FRAGMENT_ID =
            PromptTemplateId.of("chat.main.project-action.repair-fragment");
    public static final String IN_MEMORY_TEMPLATE_VERSION = "in-memory-current";

    /**
     * ProjectAction v1 协议灰度增量段原文。
     * 与 T06 第一阶段提示文案字节级一致，迁入 PromptTemplates 后由 ChatMainPromptAdapter 透出。
     */
    private static final String PROJECT_ACTION_V1_FRAGMENT_CONTENT =
            "\n\n# ProjectAction v1 协议（灰度增量）\n"
                    + "- 继续按既有约束输出 <boltArtifact> / <boltAction> 文本，不得改变 legacy artifact 结构。\n"
                    + "- 后端会在 chatMode=build 下解析 legacy artifact 并规范化为 structured projectAction 事件，与 legacy token 并存。\n"
                    + "- 不要假设前端已消费 typed event，亦不要单独输出 JSON 取代 legacy artifact。\n";

    /**
     * ProjectAction Repair 提示增量段原文。
     * 与 T06 第二阶段提示文案字节级一致，迁入 PromptTemplates 后由 ChatMainPromptAdapter 透出。
     */
    private static final String PROJECT_ACTION_REPAIR_FRAGMENT_CONTENT =
            "\n\n# ProjectAction Repair 提示（灰度增量）\n"
                    + "- 检测到上一轮的 <boltArtifact>/<boltAction> 存在路径或结构问题，请重新输出一份完整的 <boltArtifact>。\n"
                    + "- 每个 <boltAction type=\"file\"> 必须带合法的相对 filePath，禁止使用绝对路径、`..` 穿越或 .env / 凭证文件。\n"
                    + "- 修复时继续使用 legacy artifact 文本协议，不要单独输出 JSON、也不要省略 <boltAction> 内容。\n"
                    + "- 仅修复确有问题的 action，未受影响的 action 保持原样。\n";

    private PromptTemplates() {
    }

    public static List<PromptTemplate> builtIns() {
        return List.of(
                new PromptTemplate(
                        ENHANCER_SYSTEM_ID,
                        PromptTemplateType.SYSTEM,
                        "You are a senior software principal architect, you should help the user analyse the user query "
                                + "and enrich it with the necessary context and constraints to make it more specific, "
                                + "actionable, and effective. You should also ensure that the prompt is self-contained "
                                + "and uses professional language. Your response should ONLY contain the enhanced prompt "
                                + "text. Do not include any explanations, metadata, or wrapper tags.",
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        ENHANCER_USER_ID,
                        PromptTemplateType.USER,
                        enhancerUserTemplate(),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        PROMPT_ENHANCER_ID,
                        PromptTemplateType.PROMPT_ENHANCER,
                        enhancerUserTemplate(),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        LLM_DIRECT_CALL_ID,
                        PromptTemplateType.LLM_DIRECT_CALL,
                        ph("message"),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        CHAT_MAIN_SYSTEM_ID,
                        PromptTemplateType.CHAT_SYSTEM,
                        ph("system"),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        ContextPromptTemplateIds.CHAT_SUMMARY,
                        PromptTemplateType.CONTEXT_SUMMARY,
                        chatSummaryTemplate(),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        ContextPromptTemplateIds.FILE_SELECTION,
                        PromptTemplateType.CONTEXT_FILE_SELECTION,
                        fileSelectionTemplate(),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        ContextPromptTemplateIds.BUFFER_UPDATE,
                        PromptTemplateType.CONTEXT_BUFFER_UPDATE,
                        ph("message"),
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        PROJECT_ACTION_V1_FRAGMENT_ID,
                        PromptTemplateType.CHAT_SYSTEM,
                        PROJECT_ACTION_V1_FRAGMENT_CONTENT,
                        IN_MEMORY_TEMPLATE_VERSION),
                new PromptTemplate(
                        PROJECT_ACTION_REPAIR_FRAGMENT_ID,
                        PromptTemplateType.CHAT_SYSTEM,
                        PROJECT_ACTION_REPAIR_FRAGMENT_CONTENT,
                        IN_MEMORY_TEMPLATE_VERSION));
    }

    /**
     * 返回 ProjectAction v1 协议灰度增量段原文。
     * 优先从 builtIns 注册的 PromptTemplate 取出，保证调用方与版本化链路一致；注册项缺失时回退常量，避免 NPE 影响 Chat 主链路。
     */
    public static String projectActionV1Fragment() {
        return findBuiltInContent(PROJECT_ACTION_V1_FRAGMENT_ID, PROJECT_ACTION_V1_FRAGMENT_CONTENT);
    }

    /**
     * 返回 ProjectAction Repair 提示增量段原文。
     * 与 v1 增量段保持独立查询路径，便于后续按 id 单独替换或埋点。
     */
    public static String projectActionRepairFragment() {
        return findBuiltInContent(PROJECT_ACTION_REPAIR_FRAGMENT_ID, PROJECT_ACTION_REPAIR_FRAGMENT_CONTENT);
    }

    /**
     * 内存索引查找辅助：按 id 找 builtIns 模板内容，找不到时返回兜底常量。
     * 不缓存索引，避免与 builtIns 后续动态扩展产生不一致；调用频率受 Chat 主链路单次 prompt 渲染限制。
     */
    private static String findBuiltInContent(PromptTemplateId id, String fallback) {
        Map<String, PromptTemplate> index = new LinkedHashMap<>();
        for (PromptTemplate template : builtIns()) {
            index.put(template.getId().value(), template);
        }
        return Optional.ofNullable(index.get(id.value()))
                .map(PromptTemplate::getContent)
                .orElse(fallback);
    }

    private static String enhancerUserTemplate() {
        return """
                [Model: %s]

                [Provider: %s]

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
                %s
                </original_prompt>
                """.formatted(ph("model"), ph("provider"), ph("message"));
    }

    private static String chatSummaryTemplate() {
        return """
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
                """;
    }

    private static String fileSelectionTemplate() {
        return """
                You are a software engineer. You are working on a project. You have access to the following files:

                AVAILABLE FILES PATHS
                ---
                %s
                ---

                You have following code loaded in the context buffer that you can refer to:

                CURRENT CONTEXT BUFFER
                ---
                %s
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
                """.formatted(ph("availableFilePaths"), ph("currentContextBuffer"));
    }

    private static String ph(String name) {
        return "{" + "{" + name + "}" + "}";
    }
}
