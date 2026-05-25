package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptRole;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ToolChoice;
import dev.langchain4j.model.openai.OpenAiChatRequestParameters;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 将 llm 领域 prompt/options 映射为 LangChain4j 请求，隔离第三方 request 细节。
 */
@Component
public class LangChain4jMessageMapper {

    /**
     * 复用应用层准备好的桥接结果，统一生成同步调用所需的 ChatRequest。
     */
    public ChatRequest toRequest(LlmCallApplicationService.PreparedExecution preparedExecution) {
        if (preparedExecution == null) {
            return ChatRequest.builder().build();
        }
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
            if (Boolean.TRUE.equals(options == null ? null : options.getToolChoiceNone())) {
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

    private ChatMessage toMessage(LlmPromptMessage message) {
        if (message == null) {
            return null;
        }
        if (!hasText(message.getContent())) {
            throw new IllegalArgumentException("LLM prompt message content must not be empty");
        }
        LlmPromptRole role = message.getRole() == null ? LlmPromptRole.USER : message.getRole();
        return switch (role) {
            case SYSTEM -> SystemMessage.from(message.getContent());
            case ASSISTANT -> AiMessage.from(message.getContent());
            case USER -> UserMessage.from(message.getContent());
        };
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
        if (Boolean.TRUE.equals(options.getToolChoiceNone())) {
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
        if (Boolean.TRUE.equals(options == null ? null : options.getToolChoiceNone())) {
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
}
