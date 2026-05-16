package com.bolt.workbench.backend.modules.chat.application.prompt;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.application.prompt.PromptProperties;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import java.util.LinkedHashMap;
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

    public String renderSystemPrompt(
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
