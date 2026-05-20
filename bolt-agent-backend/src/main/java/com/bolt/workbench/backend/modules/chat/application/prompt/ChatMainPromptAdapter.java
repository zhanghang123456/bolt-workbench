package com.bolt.workbench.backend.modules.chat.application.prompt;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.LegacyBoltArtifactParser;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltAction;
import com.bolt.workbench.backend.modules.chat.infrastructure.projectaction.ParsedBoltArtifact;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import java.util.LinkedHashMap;
import java.util.List;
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

    private final PromptProperties promptProperties;
    private final LowRiskPromptAdapter lowRiskPromptAdapter;
    private final FeatureFlagService featureFlagService;
    private final LegacyBoltArtifactParser legacyBoltArtifactParser;
    private final ProjectActionValidator projectActionValidator;

    public String renderSystemPrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        String basePrompt = renderBasePrompt(
                command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
        String withCompositeFragments = maybeAppendConfiguredFragments(
                basePrompt, command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
        String chatMode = resolveChatMode(command);
        String withV1 = maybeAppendProjectActionV1Fragment(
                withCompositeFragments, chatMode, command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
        return maybeAppendProjectActionRepairFragment(
                withV1, chatMode, command, executionState, legacySystemPrompt, contextBuffer, contextSnapshotId);
    }

    /**
     * 渲染 Chat 主 prompt 基线。promptId 现在表示后端 chat prompt profile/template，而不是前端本地 prompt。
     */
    private String renderBasePrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        PromptTemplateId templateId = PromptTemplates.resolveChatMainTemplateId(command == null ? null : command.getPromptId());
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
     * 三闸门：双 flag 全开且 chatMode=build 时追加 ProjectAction v1 增量段，其余情况保持 base prompt 字节一致。
     */
    private String maybeAppendProjectActionV1Fragment(
            String basePrompt,
            String chatMode,
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        if (!isProjectActionPromptAugmentEnabled(chatMode)) {
            return basePrompt;
        }
        Map<String, Object> variables = buildVariables(command, legacySystemPrompt, contextBuffer);
        return nullToEmpty(basePrompt) + renderFragment(
                PromptTemplates.PROJECT_ACTION_V1_FRAGMENT_ID,
                command,
                executionState,
                contextSnapshotId,
                variables,
                PromptTemplates::projectActionV1Fragment);
    }

    /**
     * 灰度闸门：useProjectActionEvents + useProjectActionLegacyNormalize + chatMode=build 三者同时成立才启用。
     */
    private boolean isProjectActionPromptAugmentEnabled(String chatMode) {
        if (featureFlagService == null) {
            return false;
        }
        if (!featureFlagService.useProjectActionEvents()) {
            return false;
        }
        if (!featureFlagService.useProjectActionLegacyNormalize()) {
            return false;
        }
        return ChatMode.DEFAULT_VALUE.equalsIgnoreCase(chatMode);
    }

    /**
     * Repair 增量段：repair flag 单独控制；仅在 build 模式且上下文存在结构未通过校验的 legacy artifact 时追加。
     * 与 ProjectAction v1 增量段是主从关系但 flag 互相独立，避免强行耦合 events / legacy-normalize 两把主闸门。
     */
    private String maybeAppendProjectActionRepairFragment(
            String basePrompt,
            String chatMode,
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        if (!isProjectActionRepairFragmentEnabled(chatMode)) {
            return basePrompt;
        }
        if (!hasRepairableLegacyArtifact(contextBuffer)) {
            return basePrompt;
        }
        Map<String, Object> variables = buildVariables(command, legacySystemPrompt, contextBuffer);
        return nullToEmpty(basePrompt) + renderFragment(
                PromptTemplates.PROJECT_ACTION_REPAIR_FRAGMENT_ID,
                command,
                executionState,
                contextSnapshotId,
                variables,
                PromptTemplates::projectActionRepairFragment);
    }

    /**
     * Repair 闸门：useProjectActionRepair + chatMode=build 同时成立才启用，独立于主增量双 flag。
     */
    private boolean isProjectActionRepairFragmentEnabled(String chatMode) {
        if (featureFlagService == null) {
            return false;
        }
        if (!featureFlagService.useProjectActionRepair()) {
            return false;
        }
        return ChatMode.DEFAULT_VALUE.equalsIgnoreCase(chatMode);
    }

    /**
     * 触发判定：解析 contextBuffer，若存在未闭合 artifact/action、空 type 或 file action 路径被 validator 拒绝，视为需修复。
     * 解析或校验抛出运行时异常视为“无可修复信号”，安全回退到 base prompt。
     */
    private boolean hasRepairableLegacyArtifact(String contextBuffer) {
        if (contextBuffer == null || contextBuffer.isEmpty()) {
            return false;
        }
        if (legacyBoltArtifactParser == null || projectActionValidator == null) {
            return false;
        }
        List<ParsedBoltArtifact> artifacts;
        try {
            artifacts = legacyBoltArtifactParser.parse(contextBuffer);
        } catch (RuntimeException ex) {
            log.warn("Repair detection skipped: legacy artifact parse failed: {}", ex.getMessage());
            return false;
        }
        if (artifacts == null || artifacts.isEmpty()) {
            return false;
        }
        for (ParsedBoltArtifact artifact : artifacts) {
            if (artifact == null) {
                continue;
            }
            // 未闭合 artifact 视为需修复
            if (!artifact.isComplete()) {
                return true;
            }
            List<ParsedBoltAction> actions = artifact.getActions();
            if (actions == null || actions.isEmpty()) {
                continue;
            }
            for (ParsedBoltAction action : actions) {
                if (action == null || !action.isComplete()) {
                    return true;
                }
                String type = action.getType();
                if (type == null || type.isBlank()) {
                    return true;
                }
                if ("file".equalsIgnoreCase(type)) {
                    Map<String, String> attributes = action.getAttributes();
                    String filePath = attributes == null ? null : attributes.get("filepath");
                    try {
                        if (projectActionValidator.validateFilePath(filePath).isRejected()) {
                            return true;
                        }
                    } catch (RuntimeException ex) {
                        log.warn("Repair detection skipped: validator threw: {}", ex.getMessage());
                        return false;
                    }
                }
            }
        }
        return false;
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
     * 构造 Chat 主模板变量，保留 legacy system prompt 作为后端模板可包装的输入。
     */
    private Map<String, Object> buildVariables(
            ChatExecutionCommand command,
            String legacySystemPrompt,
            String contextBuffer) {
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("system", nullToEmpty(legacySystemPrompt));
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
                        "promptId", command == null ? "" : nullToEmpty(command.getPromptId())))
                .build();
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
