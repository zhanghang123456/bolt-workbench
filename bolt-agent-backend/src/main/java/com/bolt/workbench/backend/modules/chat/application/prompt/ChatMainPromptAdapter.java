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
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Chat 主系统 Prompt 灰度适配器：默认保持旧 system 拼装，灰度模式进入 Prompt 版本化链路。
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
        String chatMode = resolveChatMode(command);
        String withV1 = maybeAppendProjectActionV1Fragment(basePrompt, chatMode);
        return maybeAppendProjectActionRepairFragment(withV1, chatMode, contextBuffer);
    }

    /**
     * 渲染未经灰度增量增强的基线 prompt：IN_MEMORY 返 legacy；灰度源进入版本化链路，异常回退 legacy。
     */
    private String renderBasePrompt(
            ChatExecutionCommand command,
            ChatExecutionState executionState,
            String legacySystemPrompt,
            String contextBuffer,
            Long contextSnapshotId) {
        if (isInMemorySource()) {
            return legacySystemPrompt;
        }
        try {
            Map<String, Object> variables = new LinkedHashMap<>();
            variables.put("system", legacySystemPrompt);
            variables.put("contextBuffer", contextBuffer);
            variables.put("provider", command == null ? null : command.getProviderName());
            variables.put("model", command == null || command.getModelSelection() == null
                    ? null
                    : command.getModelSelection().getModel());
            PromptRenderContext context = PromptRenderContext.builder()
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
                    .variables(variables)
                    .metadata(Map.of("chatPromptSource", sourceName()))
                    .build();
            return lowRiskPromptAdapter.render(
                            PromptTemplates.CHAT_MAIN_SYSTEM_ID,
                            PromptTemplateType.CHAT_SYSTEM,
                            context,
                            variables,
                            () -> legacySystemPrompt)
                    .getContent();
        } catch (RuntimeException ex) {
            log.warn("Chat main prompt fallback to legacy system prompt: {}", ex.getMessage());
            return legacySystemPrompt;
        }
    }

    /**
     * 三闸门：双 flag 全开且 chatMode=build 时追加 ProjectAction v1 增量段，其余情况保持 base prompt 字节一致。
     */
    private String maybeAppendProjectActionV1Fragment(String basePrompt, String chatMode) {
        if (!isProjectActionPromptAugmentEnabled(chatMode)) {
            return basePrompt;
        }
        return basePrompt + PromptTemplates.projectActionV1Fragment();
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
    private String maybeAppendProjectActionRepairFragment(String basePrompt, String chatMode, String contextBuffer) {
        if (!isProjectActionRepairFragmentEnabled(chatMode)) {
            return basePrompt;
        }
        if (!hasRepairableLegacyArtifact(contextBuffer)) {
            return basePrompt;
        }
        return basePrompt + PromptTemplates.projectActionRepairFragment();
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

    private boolean isInMemorySource() {
        return promptProperties == null
                || promptProperties.getChatMain() == null
                || promptProperties.getChatMain().getSource() == null
                || promptProperties.getChatMain().getSource() == PromptProperties.ChatMainSource.IN_MEMORY;
    }

    private String sourceName() {
        return promptProperties == null || promptProperties.getChatMain() == null
                || promptProperties.getChatMain().getSource() == null
                ? PromptProperties.ChatMainSource.IN_MEMORY.name()
                : promptProperties.getChatMain().getSource().name();
    }

    private String resolveTraceId(ChatExecutionCommand command) {
        RequestContext requestContext = command == null ? null : command.getRequestContext();
        return requestContext == null ? null : requestContext.getTraceId();
    }

    private String resolveRunId(ChatExecutionCommand command, ChatExecutionState executionState) {
        if (executionState != null && executionState.getRunId() != null && executionState.getRunId().asLong() != null) {
            return String.valueOf(executionState.getRunId().asLong());
        }
        RequestContext requestContext = command == null ? null : command.getRequestContext();
        return requestContext == null ? null : requestContext.getRequestId();
    }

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

    private String resolveEnvironment() {
        return promptProperties == null || promptProperties.getResolution() == null
                || promptProperties.getResolution().getEnvironment() == null
                ? DEFAULT_ENVIRONMENT
                : promptProperties.getResolution().getEnvironment();
    }
}
