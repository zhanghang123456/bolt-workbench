package com.bolt.workbench.backend.modules.chat.application.prompt;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptor;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Chat 主系统 Prompt 适配器：正常路径统一走后端 Prompt registry，服务端内置模板仅作为应急 fallback。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatMainPromptAdapter {

    private static final String DEFAULT_ENVIRONMENT = "default";
    private static final String NATIVE_TOOL_ENFORCEMENT_FRAGMENT = """

            CRITICAL BUILD MODE OVERRIDE:
            The current request is in native project tool mode. Ignore any legacy text-protocol or XML-like instructions that may appear elsewhere in the prompt.
            You MUST call the provided native tools (project_write_file and, when useful, project_run_command) for project creation or file changes.
            Do NOT output project-create pseudo tags, Bolt artifact/action XML tags, markdown artifacts, or any pseudo-tool tags as normal text.
            A build response with zero native tool calls is invalid.""";

    private final PromptProperties promptProperties;
    private final LowRiskPromptAdapter lowRiskPromptAdapter;

    /**
     * 渲染 Chat 主系统 Prompt；build 模式固定使用 native tool profile，文本项目动作 repair fragment 不再参与。
     */
    public String renderSystemPrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        String basePrompt = renderBasePrompt(
                command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
        String rendered = maybeAppendConfiguredFragments(
                basePrompt, command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
        return appendNativeToolEnforcementIfNeeded(rendered, command);
    }

    /**
     * 渲染 Chat 主 prompt 基线。build/native 模式强制使用服务端内置 native prompt，避免数据库中旧发布版本继续注入文本协议。
     */
    private String renderBasePrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        PromptTemplateId templateId = resolveTemplateId(command);
        if (isBuildMode(command)) {
            return PromptTemplates.fallbackContent(templateId);
        }
        return renderPrompt(
                templateId,
                PromptTemplateType.CHAT_SYSTEM,
                buildVariables(command, legacySystemPrompt, contextBuffer),
                buildContext(command, executionState, contextSnapshotId, templateId),
                () -> PromptTemplates.fallbackContent(templateId));
    }

    /**
     * 按配置追加片段。片段内容同样走后端 Prompt registry，DB 异常时只使用服务端 fallback。
     */
    private String maybeAppendConfiguredFragments(
            String basePrompt,
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        if (promptProperties == null || promptProperties.getChatMain() == null) {
            return basePrompt;
        }
        try {
            StringBuilder builder = new StringBuilder(nullToEmpty(basePrompt));
            PromptProperties.ChatMain chatMain = promptProperties.getChatMain();
            Map<String, Object> variables = buildVariables(command, legacySystemPrompt, contextBuffer);
            if (isFragmentEnabled(chatMain.getRuntimeConstraints())) {
                builder.append(renderFragment(PromptTemplates.CHAT_MAIN_RUNTIME_CONSTRAINTS_ID,
                        command, executionState, contextSnapshotId, variables, PromptTemplates::runtimeConstraintsFragment));
            }
            if (isFragmentEnabled(chatMain.getDatabaseInstructions())) {
                builder.append(renderFragment(PromptTemplates.CHAT_MAIN_DATABASE_INSTRUCTIONS_ID,
                        command, executionState, contextSnapshotId, variables, PromptTemplates::databaseInstructionsFragment));
            }
            if (isFragmentEnabled(chatMain.getScaffoldPolicy())) {
                builder.append(renderFragment(PromptTemplates.CHAT_MAIN_SCAFFOLD_POLICY_ID,
                        command, executionState, contextSnapshotId, variables, PromptTemplates::scaffoldPolicyFragment));
            }
            return builder.toString();
        } catch (RuntimeException ex) {
            log.warn("Chat main composite fragments fallback to base prompt: {}", ex.getMessage());
            return basePrompt;
        }
    }

    /**
     * Fragment 子开关判定：null 配置等同关闭，避免配置绑定缺失造成灰度误开。
     */
    private boolean isFragmentEnabled(PromptProperties.Fragment fragment) {
        return fragment != null && fragment.isEnabled();
    }

    /**
     * 片段模板走与主模板相同的 registry 渲染路径，避免重新引入硬编码拼接分支。
     */
    private String renderFragment(
            PromptTemplateId templateId,
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Long contextSnapshotId,
            Map<String, Object> variables,
            java.util.function.Supplier<String> fallbackSupplier) {
        return renderPrompt(
                templateId,
                PromptTemplateType.CHAT_SYSTEM,
                variables,
                buildContext(command, executionState, contextSnapshotId, templateId),
                fallbackSupplier);
    }

    /**
     * 统一处理 registry 渲染异常，所有失败都退回调用方提供的服务端 fallback。
     */
    private String renderPrompt(
            PromptTemplateId templateId,
            PromptTemplateType templateType,
            Map<String, Object> variables,
            PromptRenderContext context,
            java.util.function.Supplier<String> fallbackSupplier) {
        try {
            LowRiskPromptAdapter.RenderedPrompt rendered = lowRiskPromptAdapter.render(
                    templateId,
                    templateType,
                    context,
                    variables == null ? Map.of() : variables,
                    fallbackSupplier);
            return nullToEmpty(rendered.getContent());
        } catch (RuntimeException ex) {
            log.warn("Prompt registry render fallback failed templateId={}: {}", templateId.value(), ex.getMessage());
            return nullToEmpty(fallbackSupplier == null ? null : fallbackSupplier.get());
        }
    }

    /**
     * Build/native mode must not inherit old frontend text-protocol instructions from database templates.
     * Appending this hard override keeps existing DB prompt versions usable while making native tool calling authoritative.
     */
    private String appendNativeToolEnforcementIfNeeded(String rendered, ChatExecutionCommand command) {
        if (!isBuildMode(command)) {
            return rendered;
        }
        return nullToEmpty(rendered) + NATIVE_TOOL_ENFORCEMENT_FRAGMENT;
    }

    /**
     * 构造 Chat 主模板变量，保留 legacy system prompt 作为后端模板可包装的输入。
     */
    private Map<String, Object> buildVariables(
            ChatExecutionCommand command,
            String legacySystemPrompt,
            String contextBuffer) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("system", isBuildMode(command) ? "" : nullToEmpty(legacySystemPrompt));
        variables.put("contextBuffer", nullToEmpty(contextBuffer));
        variables.put("provider", nullToEmpty(command == null ? null : command.getProviderName()));
        variables.put("model", nullToEmpty(command == null || command.getModelSelection() == null
                ? null
                : command.getModelSelection().getModel()));
        return variables;
    }

    /**
     * 构造 resolution/render/snapshot 上下文，确保 promptId 与实际模板 key 可追踪。
     */
    private PromptRenderContext buildContext(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            Long contextSnapshotId,
            PromptTemplateId templateId) {
        boolean nativeToolMode = isBuildMode(command);
        return PromptRenderContext.builder()
                .traceId(resolveTraceId(command))
                .runId(resolveRunId(command, executionState))
                .conversationId(resolveConversationId(command))
                .contextSnapshotId(contextSnapshotId == null ? null : String.valueOf(contextSnapshotId))
                .provider(command == null ? null : command.getProviderName())
                .model(command == null || command.getModelSelection() == null
                        ? null
                        : command.getModelSelection().getModel())
                .chatMode(resolveChatMode(command))
                .environment(resolveEnvironment())
                .metadata(Map.of(
                        "chatPromptSource", "DB_ONLY",
                        "templateKey", templateId.value(),
                        "promptId", command == null ? "" : nullToEmpty(command.getPromptId()),
                        "nativeToolMode", nativeToolMode,
                        "toolSchemaHash", nativeToolMode ? toolSchemaHash() : "",
                        "toolDescriptorVersion", nativeToolMode ? ProjectActionToolDescriptors.SCHEMA_VERSION : ""))
                .build();
    }

    /**
     * build 模式强制选择 native-tools profile；其他模式继续按后端 profile/template id 解析。
     */
    private PromptTemplateId resolveTemplateId(ChatExecutionCommand command) {
        if (isBuildMode(command)) {
            return PromptTemplates.CHAT_MAIN_SYSTEM_NATIVE_TOOLS_ID;
        }
        return PromptTemplates.resolveChatMainTemplateId(command == null ? null : command.getPromptId());
    }

    /**
     * build 是项目动作唯一启用模式；空 chatMode 兼容旧请求并按 build 处理。
     */
    private boolean isBuildMode(ChatExecutionCommand command) {
        return ChatMode.DEFAULT_VALUE.equalsIgnoreCase(resolveChatMode(command));
    }

    /**
     * 生成 BASIC_SET 聚合 hash，写入 prompt snapshot metadata 便于定位一次渲染使用的工具契约。
     */
    private String toolSchemaHash() {
        String hashesJson = ProjectActionToolDescriptors.BASIC_SET.stream()
                .map(ProjectActionToolDescriptor::getSchemaHash)
                .sorted()
                .map(hash -> "\"" + hash + "\"")
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));
        return ProjectActionToolDescriptors.schemaHash(hashesJson);
    }

    /**
     * traceId 仅来自请求上下文，缺失时交由下游 snapshot best-effort 处理。
     */
    private String resolveTraceId(ChatExecutionCommand command) {
        RequestContext requestContext = command == null ? null : command.getRequestContext();
        return requestContext == null ? null : requestContext.getTraceId();
    }

    /**
     * runId 优先使用真实 ChatRun id，尚未落库时退回 requestId 以便串联日志。
     */
    private String resolveRunId(ChatExecutionCommand command, ChatExecutionState executionState) {
        if (executionState != null && executionState.getRunId() != null && executionState.getRunId().asLong() != null) {
            return String.valueOf(executionState.getRunId().asLong());
        }
        RequestContext requestContext = command == null ? null : command.getRequestContext();
        return requestContext == null ? null : requestContext.getRequestId();
    }

    /**
     * conversationId 透传给 resolution seed，避免 rollout 在同一会话内抖动。
     */
    private String resolveConversationId(ChatExecutionCommand command) {
        RequestContext requestContext = command == null ? null : command.getRequestContext();
        return requestContext == null ? null : requestContext.getConversationId();
    }

    /**
     * Prompt 版本匹配使用统一默认 mode，避免和 ChatRun 落库维度产生分叉。
     */
    private String resolveChatMode(ChatExecutionCommand command) {
        return ChatMode.resolveValue(command == null ? null : command.getChatMode());
    }

    /**
     * 默认环境保持 default，配置存在时统一由 PromptProperties 控制。
     */
    private String resolveEnvironment() {
        return promptProperties == null || promptProperties.getResolution() == null
                || promptProperties.getResolution().getEnvironment() == null
                ? DEFAULT_ENVIRONMENT
                : promptProperties.getResolution().getEnvironment();
    }

    /**
     * 模板变量统一把 null 转成空字符串，避免 SIMPLE_PLACEHOLDER 渲染失败。
     */
    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
