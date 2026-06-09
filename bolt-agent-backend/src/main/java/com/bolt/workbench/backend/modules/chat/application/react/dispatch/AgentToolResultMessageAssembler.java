package com.bolt.workbench.backend.modules.chat.application.react.dispatch;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 将 assistant tool-call message 与 tool result batch 重新装配成下一轮 LLM 输入消息。
 */
@Component
@RequiredArgsConstructor
public class AgentToolResultMessageAssembler {

    private final ObjectMapper objectMapper;

    /**
     * 下一轮消息先补本步 assistant tool-call message，再逐条追加 tool result message。
     */
    public List<ChatMessage> appendToolResults(
            List<ChatMessage> messages,
            ChatMessage assistantToolCallMessage,
            AgentToolResultBatch toolResultBatch) {
        List<ChatMessage> nextMessages = messages == null ? new ArrayList<>() : new ArrayList<>(messages);
        if (assistantToolCallMessage != null) {
            nextMessages.add(assistantToolCallMessage);
        }
        if (toolResultBatch == null || toolResultBatch.getToolResults() == null) {
            return nextMessages;
        }
        for (AgentToolResultItem result : toolResultBatch.getToolResults()) {
            nextMessages.add(toToolResultMessage(result));
        }
        return nextMessages;
    }

    public ChatMessage toAssistantToolCallMessage(String assistantText, List<LlmToolCall> toolCalls) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("toolCalls", toolCalls == null ? List.of() : toolCalls);
        return new ChatMessage(
                null,
                ChatMessageRole.ASSISTANT,
                assistantText,
                List.of(),
                List.of(),
                List.of(),
                extra);
    }

    private ChatMessage toToolResultMessage(AgentToolResultItem result) {
        LlmToolResult toolResult = LlmToolResult.builder()
                .toolCallId(result == null ? null : result.getToolCallId())
                .toolName(result == null ? null : result.getToolName())
                .text(serializeToolResult(result))
                .error(isError(result == null ? null : result.getStatus()))
                .build();
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("toolResult", toolResult);
        return new ChatMessage(
                null,
                ChatMessageRole.TOOL,
                toolResult.getText(),
                List.of(),
                List.of(),
                List.of(),
                extra);
    }

    private String serializeToolResult(AgentToolResultItem result) {
        try {
            return objectMapper.writeValueAsString(result == null ? Map.of() : result);
        } catch (JsonProcessingException ex) {
            return result == null ? "{}" : "{\"summary\":\"" + safeJsonString(result.getSummary()) + "\"}";
        }
    }

    private boolean isError(String status) {
        return "error".equalsIgnoreCase(status)
                || "timeout".equalsIgnoreCase(status)
                || "cancelled".equalsIgnoreCase(status);
    }

    private String safeJsonString(String value) {
        return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
