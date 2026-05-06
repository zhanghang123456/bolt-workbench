package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;

import java.util.List;

/**
 * 固化阶段 1.3 所需模板，确保 prompt 不再散落在调用方。
 */
public final class PromptTemplates {

    public static final PromptTemplateId ENHANCER_SYSTEM_ID = PromptTemplateId.of("enhancer.system");
    public static final PromptTemplateId ENHANCER_USER_ID = PromptTemplateId.of("enhancer.user");
    public static final PromptTemplateId CHAT_MAIN_SYSTEM_ID = PromptTemplateId.of("chat.main.system");
    public static final PromptTemplateId PROMPT_ENHANCER_ID = PromptTemplateId.of("llm.prompt-enhancer");
    public static final PromptTemplateId LLM_DIRECT_CALL_ID = PromptTemplateId.of("llm.direct-call");
    public static final String IN_MEMORY_TEMPLATE_VERSION = "in-memory-current";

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
                        IN_MEMORY_TEMPLATE_VERSION));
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
