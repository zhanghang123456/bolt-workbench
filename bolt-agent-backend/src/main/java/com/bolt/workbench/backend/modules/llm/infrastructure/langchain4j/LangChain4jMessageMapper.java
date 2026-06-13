package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ToolChoice;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 将 llm 领域 prompt/options 映射为 LangChain4j 请求，隔离第三方 request 细节。
 */
@Component
@Slf4j
public class LangChain4jMessageMapper {

    @Value("${bolt.llm.debug.log-full-prompt:false}")
    private boolean logFullPrompt;

    /**
     * 复用应用层准备好的桥接结果，统一生成同步调用所需的 ChatRequest。
     */
    public ChatRequest toRequest(LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (preparedExecution == null) {
            return ChatRequest.builder().build();
        }
        logFullPromptIfEnabled(preparedExecution);
        return toRequest(
                preparedExecution.getPrompt(),
                preparedExecution.getOptions(),
                preparedExecution.getBridge() == null ? null : preparedExecution.getBridge().getModelSelection());
    }

    /**
     * 同时处理 system/user/assistant 消息以及 token、temperature 等公共参数。
     */
    ChatRequest toRequest(LlmPrompt prompt, LlmExecutionOptions options, ModelSelection modelSelection) {
        ChatRequest.Builder builder = ChatRequest.builder()
                .messages(toMessages(prompt));
        if (shouldUseOpenAiReasoningParameters(options, modelSelection)) {
            builder.parameters(buildOpenAiReasoningParameters(options, modelSelection));
        } else if (shouldUseOpenAiCompatibleParameters(modelSelection)) {
            builder.parameters(buildOpenAiCompatibleParameters(options, modelSelection));
        } else {
            if (options != null && options.getTemperature() != null) {
                builder.temperature(options.getTemperature());
            }
            if (shouldApplyToolChoiceNone(options)) {
                builder.toolChoice(ToolChoice.NONE);
            }
            if (options != null && options.getMaxTokens() != null) {
                builder.maxOutputTokens(options.getMaxTokens());
            }
            // Native tools for non OpenAI-compatible providers stay on the generic ChatRequest parameters.
            List<ToolSpecification> toolSpecifications = options == null ? null : options.getToolSpecifications();
            if (toolSpecifications != null && !toolSpecifications.isEmpty()) {
                builder.toolSpecifications(toolSpecifications);
            }
        }
        return builder.build();
    }

    private List<ChatMessage> toMessages(LlmPrompt prompt) {
        List<ChatMessage> messages = new ArrayList<>();
        if (prompt == null) {
            return messages;
        }
        if (hasText(prompt.getSystem())) {
            messages.add(SystemMessage.from(prompt.getSystem()));
        }
        if (prompt.getMessages() == null) {
            return messages;
        }
        for (LlmPromptMessage message : prompt.getMessages()) {
            ChatMessage mappedMessage = toMessage(message);
            if (mappedMessage != null) {
                messages.add(mappedMessage);
            }
        }
        return messages;
    }

    /**
     * 本地 debug 时输出真实进入 LangChain4j 映射前的完整 prompt；默认关闭，避免泄露上下文与用户输入。
     */
    private void logFullPromptIfEnabled(LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (!logFullPrompt || preparedExecution == null || !log.isInfoEnabled()) {
            return;
        }
        ModelSelection modelSelection = preparedExecution.getBridge() == null
                ? null
                : preparedExecution.getBridge().getModelSelection();
        String traceId = preparedExecution.getRequestContext() == null
                ? null
                : preparedExecution.getRequestContext().getTraceId();
        String requestId = preparedExecution.getRequestContext() == null
                ? null
                : preparedExecution.getRequestContext().getRequestId();
        String conversationId = preparedExecution.getRequestContext() == null
                ? null
                : preparedExecution.getRequestContext().getConversationId();
        log.info(
                "LLM full prompt debug traceId={} requestId={} conversationId={} useCase={} provider={} model={}{}",
                traceId,
                requestId,
                conversationId,
                preparedExecution.getUseCase(),
                modelSelection == null ? null : modelSelection.getProvider(),
                modelSelection == null ? null : modelSelection.getModel(),
                formatPrompt(preparedExecution.getPrompt()));
    }

    /**
     * 按 role 分段输出 prompt，避免多轮消息混在一起难以定位最终请求内容。
     */
    private String formatPrompt(LlmPrompt prompt) {
        StringBuilder builder = new StringBuilder();
        builder.append(System.lineSeparator()).append("===== BEGIN LLM FULL PROMPT =====");
        if (prompt == null) {
            builder.append(System.lineSeparator()).append("(empty prompt)");
            return builder.append(System.lineSeparator()).append("===== END LLM FULL PROMPT =====").toString();
        }
        if (hasText(prompt.getSystem())) {
            appendSection(builder, "system", prompt.getSystem());
        }
        if (prompt.getMessages() != null) {
            for (int index = 0; index < prompt.getMessages().size(); index++) {
                LlmPromptMessage message = prompt.getMessages().get(index);
                if (message == null) {
                    continue;
                }
                LlmPromptRole role = message.getRole() == null ? LlmPromptRole.USER : message.getRole();
                appendMessageSection(builder, role.name().toLowerCase() + " #" + (index + 1), role, message);
            }
        }
        return builder.append(System.lineSeparator()).append("===== END LLM FULL PROMPT =====").toString();
    }

    /**
     * 每个消息段保留原始换行，方便在终端中直接核对完整上下文与用户输入。
     */
    private void appendSection(StringBuilder builder, String title, String content) {
        appendSectionHeader(builder, title);
        builder.append(content == null ? "" : content);
    }

    private void appendMessageSection(
            StringBuilder builder,
            String title,
            LlmPromptRole role,
            LlmPromptMessage message) {
        appendSectionHeader(builder, title);
        if (role == LlmPromptRole.ASSISTANT && hasToolCalls(message.getToolCalls())) {
            builder.append("toolCalls=").append(formatToolCalls(message.getToolCalls()));
            appendLineIfContentFollows(builder, message.getContent());
        }
        if (role == LlmPromptRole.TOOL && message.getToolResult() != null) {
            appendToolResult(builder, message.getToolResult());
            appendLineIfContentFollows(builder, message.getContent());
        }
        builder.append(message.getContent() == null ? "" : message.getContent());
    }

    private void appendSectionHeader(StringBuilder builder, String title) {
        builder.append(System.lineSeparator())
                .append("----- ")
                .append(title)
                .append(" -----")
                .append(System.lineSeparator());
    }

    private String formatToolCalls(List<LlmToolCall> toolCalls) {
        if (!hasToolCalls(toolCalls)) {
            return "[]";
        }
        StringBuilder builder = new StringBuilder("[");
        for (int index = 0; index < toolCalls.size(); index++) {
            if (index > 0) {
                builder.append(", ");
            }
            LlmToolCall toolCall = toolCalls.get(index);
            if (toolCall == null) {
                builder.append("null");
                continue;
            }
            builder.append("{id=")
                    .append(toolCall.getToolCallId())
                    .append(", name=")
                    .append(toolCall.getToolName());
            if (toolCall.getToolCallIndex() != null) {
                builder.append(", index=").append(toolCall.getToolCallIndex());
            }
            builder.append(", arguments=")
                    .append(toolCall.getArgumentsJson())
                    .append("}");
        }
        return builder.append("]").toString();
    }

    private void appendToolResult(StringBuilder builder, LlmToolResult toolResult) {
        builder.append("toolCallId=").append(toolResult.getToolCallId())
                .append(System.lineSeparator())
                .append("toolName=").append(toolResult.getToolName())
                .append(System.lineSeparator())
                .append("isError=").append(toolResult.getError())
                .append(System.lineSeparator())
                .append("text=").append(toolResult.getText());
    }

    private void appendLineIfContentFollows(StringBuilder builder, String content) {
        if (content != null) {
            builder.append(System.lineSeparator());
        }
    }

    private ChatMessage toMessage(LlmPromptMessage message) {
        if (message == null) {
            return null;
        }
        LlmPromptRole role = message.getRole() == null ? LlmPromptRole.USER : message.getRole();
        return switch (role) {
            case SYSTEM -> SystemMessage.from(message.getContent());
            case ASSISTANT -> toAssistantMessage(message);
            case USER -> toUserMessage(message);
            case TOOL -> toToolResultMessage(message.getToolResult());
        };
    }

    private ChatMessage toAssistantMessage(LlmPromptMessage message) {
        if (!hasText(message.getContent()) && !hasToolCalls(message.getToolCalls())) {
            throw new IllegalArgumentException("Assistant prompt message must include text or tool calls");
        }
        return AiMessage.builder()
                .text(blankToNull(message.getContent()))
                .toolExecutionRequests(toToolExecutionRequests(message.getToolCalls()))
                .build();
    }

    private ChatMessage toUserMessage(LlmPromptMessage message) {
        if (!hasText(message.getContent())) {
            throw new IllegalArgumentException("LLM prompt message content must not be empty");
        }
        return UserMessage.from(message.getContent());
    }

    private ChatMessage toToolResultMessage(LlmToolResult toolResult) {
        if (toolResult == null || !hasText(toolResult.getToolCallId()) || !hasText(toolResult.getToolName())) {
            throw new IllegalArgumentException("Tool result prompt message requires toolCallId and toolName");
        }
        return ToolExecutionResultMessage.builder()
                .id(toolResult.getToolCallId())
                .toolName(toolResult.getToolName())
                .text(blankToNull(toolResult.getText()))
                .isError(toolResult.getError())
                .build();
    }

    private List<ToolExecutionRequest> toToolExecutionRequests(List<LlmToolCall> toolCalls) {
        if (!hasToolCalls(toolCalls)) {
            return List.of();
        }
        return toolCalls.stream()
                .map(this::toToolExecutionRequest)
                .toList();
    }

    private ToolExecutionRequest toToolExecutionRequest(LlmToolCall toolCall) {
        if (toolCall == null || !hasText(toolCall.getToolName())) {
            throw new IllegalArgumentException("Tool call prompt message requires toolName");
        }
        return ToolExecutionRequest.builder()
                .id(blankToNull(toolCall.getToolCallId()))
                .name(toolCall.getToolName())
                .arguments(blankToNull(toolCall.getArgumentsJson()))
                .build();
    }

    private boolean shouldUseOpenAiReasoningParameters(LlmExecutionOptions options, ModelSelection modelSelection) {
        if (options == null || options.getMaxCompletionTokens() == null || !Boolean.TRUE.equals(options.getReasoningModel())) {
            return false;
        }
        String provider = modelSelection == null ? null : modelSelection.getProvider();
        return "OpenAI".equals(provider)
                || "OpenRouter".equals(provider)
                || "LMStudio".equals(provider)
                || "OpenAILike".equals(provider);
    }

    private OpenAiChatRequestParameters buildOpenAiReasoningParameters(
            LlmExecutionOptions options,
            ModelSelection modelSelection) {
        OpenAiChatRequestParameters.Builder builder = OpenAiChatRequestParameters.builder()
                .maxCompletionTokens(options.getMaxCompletionTokens());
        if (options.getTemperature() != null) {
            builder.temperature(options.getTemperature());
        }
        if (shouldApplyToolChoiceNone(options)) {
            builder.toolChoice(ToolChoice.NONE);
        }
        // T07 子阶段 C / Block A：reasoning 分支同样保留 native tool toolSpecifications，避免 reasoning + native tool 同开时丢失工具下发。
        List<ToolSpecification> toolSpecifications = options.getToolSpecifications();
        if (toolSpecifications != null && !toolSpecifications.isEmpty()) {
            builder.toolSpecifications(toolSpecifications);
        }
        applyOpenRouterReasoningExclude(builder, modelSelection);
        return builder.build();
    }


    /**
     * LangChain4j OpenAI-compatible adapters serialize tools from OpenAiChatRequestParameters, not the generic
     * ChatRequest top-level field. Keep all OpenAI-compatible providers on this branch so native tools reach the
     * actual HTTP request body as `tools`.
     */
    private OpenAiChatRequestParameters buildOpenAiCompatibleParameters(
            LlmExecutionOptions options,
            ModelSelection modelSelection) {
        OpenAiChatRequestParameters.Builder builder = OpenAiChatRequestParameters.builder();
        if (options != null && options.getTemperature() != null) {
            builder.temperature(options.getTemperature());
        }
        if (shouldApplyToolChoiceNone(options)) {
            builder.toolChoice(ToolChoice.NONE);
        }
        if (options != null && options.getMaxTokens() != null) {
            builder.maxOutputTokens(options.getMaxTokens());
        }
        List<ToolSpecification> toolSpecifications = options == null ? null : options.getToolSpecifications();
        if (toolSpecifications != null && !toolSpecifications.isEmpty()) {
            builder.toolSpecifications(toolSpecifications);
        }
        applyOpenRouterReasoningExclude(builder, modelSelection);
        return builder.build();
    }

    private boolean shouldUseOpenAiCompatibleParameters(ModelSelection modelSelection) {
        String provider = modelSelection == null ? null : modelSelection.getProvider();
        return "OpenAI".equals(provider)
                || "Deepseek".equals(provider)
                || "OpenRouter".equals(provider)
                || "LMStudio".equals(provider)
                || "OpenAILike".equals(provider);
    }

    /**
     * native tools 存在时不能同时下发 ToolChoice.NONE，否则 provider 会被明确禁止产生 tool calls。
     */
    private boolean shouldApplyToolChoiceNone(LlmExecutionOptions options) {
        return Boolean.TRUE.equals(options == null ? null : options.getToolChoiceNone())
                && !hasToolSpecifications(options);
    }

    private boolean hasToolSpecifications(LlmExecutionOptions options) {
        List<ToolSpecification> toolSpecifications = options == null ? null : options.getToolSpecifications();
        return toolSpecifications != null && !toolSpecifications.isEmpty();
    }

    /**
     * 只在 OpenRouter 请求中排除 reasoning 字段，避免影响其它 OpenAI-compatible provider。
     */
    private void applyOpenRouterReasoningExclude(
            OpenAiChatRequestParameters.Builder builder,
            ModelSelection modelSelection) {
        if (!shouldExcludeOpenRouterReasoning(modelSelection)) {
            return;
        }
        builder.customParameters(Map.of("reasoning", Map.of("exclude", true)));
    }

    private boolean shouldExcludeOpenRouterReasoning(ModelSelection modelSelection) {
        return modelSelection != null && "OpenRouter".equals(modelSelection.getProvider());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private boolean hasToolCalls(List<LlmToolCall> toolCalls) {
        return toolCalls != null && !toolCalls.isEmpty();
    }

    private String blankToNull(String value) {
        return hasText(value) ? value : null;
    }
}
