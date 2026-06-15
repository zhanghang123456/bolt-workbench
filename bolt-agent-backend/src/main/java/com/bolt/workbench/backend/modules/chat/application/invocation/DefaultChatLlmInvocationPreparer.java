package com.bolt.workbench.backend.modules.chat.application.invocation;

import com.bolt.workbench.backend.modules.chat.application.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.invocation.ChatMainPromptAdapter;
import com.bolt.workbench.backend.modules.chat.application.react.LlmToolHistoryCompactor;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolGate;
import com.bolt.workbench.backend.modules.chat.application.tool.ChatNativeToolSelection;
import com.bolt.workbench.backend.modules.chat.application.tool.ProjectActionNativeModeResolver;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolSpecificationMapper;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.agent.tool.ToolSpecification;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
@Slf4j
public class DefaultChatLlmInvocationPreparer implements ChatLlmInvocationPreparer {

    private final LlmCallApplicationService llmCallApplicationService;
    private final ChatMainPromptAdapter chatMainPromptAdapter;
    private final LlmToolHistoryCompactor llmToolHistoryCompactor;
    private final ChatNativeToolGate chatNativeToolGate;
    private final ProjectActionNativeModeResolver projectActionNativeModeResolver;
    private final ProjectActionToolSpecificationMapper projectActionToolSpecificationMapper;

    @Override
    public LlmCallApplicationService.PreparedExecution prepareStreamingExecution(
            ChatExecutionCommand command,
            String contextBuffer,
            ChatExecutionState executionState,
            List<ChatMessage> messages) {
        LlmCallApplicationService.PreparedExecution preparedExecution = llmCallApplicationService.prepareExecution(
                toLlmExecutionCommand(command, messages, contextBuffer, executionState),
                ProviderRuntimeUseCase.CHAT_STREAM);
        applyRuntimeMetadata(executionState, preparedExecution);
        ChatNativeToolSelection nativeToolSelection = selectNativeToolSelection(preparedExecution);
        applyNativeToolWiring(preparedExecution, nativeToolSelection);
        syncNativeToolModeToState(executionState, preparedExecution.getOptions());
        return preparedExecution;
    }

    private LlmExecutionCommand toLlmExecutionCommand(
            ChatExecutionCommand command,
            List<ChatMessage> messages,
            String contextBuffer,
            ChatExecutionState executionState) {
        return LlmExecutionCommand.builder()
                .requestContext(command == null ? null : command.getRequestContext())
                .modelSelection(command == null ? null : command.getModelSelection())
                .providerName(command == null ? null : command.getProviderName())
                .prompt(toPrompt(command, messages, contextBuffer, executionState))
                .options(LlmExecutionOptions.builder()
                        .streamOutput(true)
                        .build())
                .providerConfig(command == null ? null : command.getProviderConfig())
                .build();
    }

    private void applyNativeToolWiring(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            ChatNativeToolSelection selection) {
        if (preparedExecution == null || selection == null || !selection.isNativeEnabled()) {
            return;
        }
        if (projectActionToolSpecificationMapper == null) {
            throw new IllegalStateException("ProjectActionToolSpecificationMapper is required when native tool mode is enabled");
        }
        LlmExecutionOptions options = preparedExecution.getOptions();
        if (options == null) {
            return;
        }
        List<ToolSpecification> specs = projectActionToolSpecificationMapper.toSpecifications(selection.getToolDescriptors());
        if (specs == null || specs.isEmpty()) {
            return;
        }
        options.setToolSpecifications(specs);
        options.setNativeToolMode(true);
        options.setNativeToolSchemaHash(selection.getToolSchemaHash());
        options.setNativeToolStrictStatus(selection.isStrictMode() ? "strict_supported" : strictStatus(selection));
        if (preparedExecution.getNativeToolMode() == null || !preparedExecution.getNativeToolMode()) {
            log.debug("PreparedExecution nativeToolMode remains immutable; options carry effective native mode");
        }
    }

    private String strictStatus(ChatNativeToolSelection selection) {
        String strict = selection == null || selection.getCapabilitySummary() == null
                ? null
                : selection.getCapabilitySummary().get("strictToolCalling");
        if (strict == null || strict.isBlank()) {
            return "strict_unknown";
        }
        return "SUPPORTED".equalsIgnoreCase(strict) ? "strict_supported" : "strict_" + strict.toLowerCase(java.util.Locale.ROOT);
    }

    public static boolean syncNativeToolModeToState(ChatExecutionState executionState, LlmExecutionOptions options) {
        if (executionState == null) {
            return false;
        }
        boolean enabled = options != null && options.nativeToolModeEnabled();
        if (enabled) {
            executionState.setNativeToolModeEnabled(true);
            executionState.recordNativeToolSchema(options.getNativeToolSchemaHash());
        }
        return enabled;
    }

    private ChatNativeToolSelection selectNativeToolSelection(
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        ModelCapabilityProfile capability = preparedExecution == null
                || preparedExecution.getBridge() == null
                || preparedExecution.getBridge().getRuntimeProfile() == null
                ? null
                : preparedExecution.getBridge().getRuntimeProfile().getCapability();
        ChatNativeToolSelection selection;
        if (projectActionNativeModeResolver != null) {
            selection = projectActionNativeModeResolver.resolve(capability);
        } else if (chatNativeToolGate != null) {
            selection = chatNativeToolGate.select(capability);
        } else {
            selection = ChatNativeToolSelection.disabled();
        }
        if (selection.isNativeEnabled()) {
            log.info("ProjectAction native tool calling gate=open, descriptors={}", selection.getToolDescriptors().size());
        } else if (log.isDebugEnabled()) {
            log.debug("ProjectAction native tool calling gate=closed, reason={}", selection.getReasonCode());
        }
        return selection;
    }

    private LlmPrompt toPrompt(
            ChatExecutionCommand command,
            List<ChatMessage> messages,
            String contextBuffer,
            ChatExecutionState executionState) {
        StringBuilder systemBuilder = new StringBuilder();
        appendLine(systemBuilder, contextBuffer);
        List<LlmPromptMessage> promptMessages = new ArrayList<>();
        if (messages != null) {
            for (ChatMessage message : messages) {
                appendPromptMessage(systemBuilder, promptMessages, message);
            }
        }
        String legacySystemPrompt = blankToNull(systemBuilder.toString());
        String systemPrompt = chatMainPromptAdapter == null
                ? legacySystemPrompt
                : chatMainPromptAdapter.renderSystemPrompt(command, executionState, legacySystemPrompt, contextBuffer);
        LlmPrompt rawPrompt = new LlmPrompt(blankToNull(systemPrompt), promptMessages);
        return llmToolHistoryCompactor == null ? rawPrompt : llmToolHistoryCompactor.compact(rawPrompt);
    }

    private void appendPromptMessage(StringBuilder systemBuilder, List<LlmPromptMessage> promptMessages, ChatMessage message) {
        if (message == null) {
            return;
        }
        String content = extractMessageText(message);
        List<LlmToolCall> toolCalls = extractAssistantToolCalls(message);
        LlmToolResult toolResult = extractToolResult(message);
        if (content == null || content.isBlank()) {
            if ((toolCalls == null || toolCalls.isEmpty()) && toolResult == null) {
                return;
            }
        }
        if (message.getRole() == ChatMessageRole.SYSTEM) {
            appendLine(systemBuilder, content);
            return;
        }
        if (message.getRole() == ChatMessageRole.ASSISTANT && toolCalls != null && !toolCalls.isEmpty()) {
            promptMessages.add(LlmPromptMessage.assistantToolCalls(content, toolCalls));
            return;
        }
        if (message.getRole() == ChatMessageRole.TOOL && toolResult != null) {
            promptMessages.add(LlmPromptMessage.toolResult(toolResult));
            return;
        }
        LlmPromptRole promptRole = toPromptRole(message.getRole());
        if (promptRole != null && content != null && !content.isBlank()) {
            promptMessages.add(LlmPromptMessage.text(promptRole, content));
        }
    }

    private String extractMessageText(ChatMessage message) {
        String partText = joinPartTexts(message == null ? null : message.getParts());
        if (partText != null) {
            return partText;
        }
        return extractTextValue(message == null ? null : message.getContent());
    }

    private String joinPartTexts(List<ChatMessagePart> parts) {
        if (parts == null || parts.isEmpty()) {
            return null;
        }
        StringBuilder builder = new StringBuilder();
        for (ChatMessagePart part : parts) {
            if (part != null && part.getText() != null && !part.getText().isBlank()) {
                appendLine(builder, part.getText());
            }
        }
        return blankToNull(builder.toString());
    }

    private String extractTextValue(Object value) {
        if (value instanceof String text) {
            return blankToNull(text);
        }
        if (value instanceof List<?> list) {
            StringBuilder builder = new StringBuilder();
            for (Object item : list) {
                appendLine(builder, extractTextValue(item));
            }
            return blankToNull(builder.toString());
        }
        if (value instanceof Map<?, ?> map) {
            if (map.get("text") != null) {
                return extractTextValue(map.get("text"));
            }
            if (map.get("content") != null) {
                return extractTextValue(map.get("content"));
            }
        }
        return null;
    }

    private LlmPromptRole toPromptRole(ChatMessageRole role) {
        if (role == null) {
            return null;
        }
        return switch (role) {
            case USER -> LlmPromptRole.USER;
            case ASSISTANT -> LlmPromptRole.ASSISTANT;
            case TOOL -> LlmPromptRole.TOOL;
            default -> null;
        };
    }

    @SuppressWarnings("unchecked")
    private List<LlmToolCall> extractAssistantToolCalls(ChatMessage message) {
        Object value = message == null || message.getExtra() == null ? null : message.getExtra().get("toolCalls");
        if (!(value instanceof List<?> rawList) || rawList.isEmpty()) {
            return List.of();
        }
        List<LlmToolCall> toolCalls = new ArrayList<>();
        for (Object item : rawList) {
            if (item instanceof LlmToolCall toolCall) {
                toolCalls.add(toolCall);
                continue;
            }
            if (item instanceof Map<?, ?> map) {
                toolCalls.add(LlmToolCall.builder()
                        .toolCallId(stringValue(map.get("toolCallId")))
                        .toolCallIndex(intValue(map.get("toolCallIndex")))
                        .toolName(stringValue(map.get("toolName")))
                        .argumentsJson(stringValue(map.get("argumentsJson")))
                        .build());
            }
        }
        return toolCalls;
    }

    private LlmToolResult extractToolResult(ChatMessage message) {
        Object value = message == null || message.getExtra() == null ? null : message.getExtra().get("toolResult");
        if (value instanceof LlmToolResult toolResult) {
            return toolResult;
        }
        if (value instanceof Map<?, ?> map) {
            return LlmToolResult.builder()
                    .toolCallId(stringValue(map.get("toolCallId")))
                    .toolName(stringValue(map.get("toolName")))
                    .text(stringValue(map.get("text")))
                    .error(booleanValue(map.get("error")))
                    .build();
        }
        return null;
    }

    private String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Integer intValue(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        return null;
    }

    private Boolean booleanValue(Object value) {
        if (value instanceof Boolean bool) {
            return bool;
        }
        return null;
    }

    private void appendLine(StringBuilder builder, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!builder.isEmpty()) {
            builder.append('\n');
        }
        builder.append(value);
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private void applyRuntimeMetadata(
            ChatExecutionState executionState,
            LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (executionState == null || preparedExecution == null || preparedExecution.getBridge() == null) {
            return;
        }
        ProviderRuntimeProfile runtimeProfile = preparedExecution.getBridge().getRuntimeProfile();
        ProviderResolutionTrace resolutionTrace = runtimeProfile == null ? null : runtimeProfile.getResolutionTrace();
        executionState.recordRuntimeResolution(
                runtimeProfile == null ? null : runtimeProfile.getProvider(),
                runtimeProfile == null ? null : runtimeProfile.getModel(),
                resolutionTrace == null ? null : resolutionTrace.getCredentialSource());
    }
}
