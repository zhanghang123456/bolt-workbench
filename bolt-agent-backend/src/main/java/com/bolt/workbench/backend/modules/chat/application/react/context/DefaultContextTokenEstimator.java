package com.bolt.workbench.backend.modules.chat.application.react.context;

import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolCall;
import com.bolt.workbench.backend.modules.llm.domain.LlmToolResult;
import org.springframework.stereotype.Component;

@Component
public class DefaultContextTokenEstimator implements ContextTokenEstimator {

    @Override
    public long estimate(LlmPrompt prompt) {
        if (prompt == null) {
            return 0L;
        }
        long totalChars = textLength(prompt.getSystem());
        if (prompt.getMessages() != null) {
            for (LlmPromptMessage message : prompt.getMessages()) {
                totalChars += estimateMessage(message);
            }
        }
        return (long) Math.ceil(totalChars / 4.0d);
    }

    private long estimateMessage(LlmPromptMessage message) {
        if (message == null) {
            return 0L;
        }
        long totalChars = textLength(message.getContent());
        if (message.getToolCalls() != null) {
            for (LlmToolCall toolCall : message.getToolCalls()) {
                totalChars += textLength(toolCall == null ? null : toolCall.getArgumentsJson());
                totalChars += textLength(toolCall == null ? null : toolCall.getToolName());
                totalChars += textLength(toolCall == null ? null : toolCall.getToolCallId());
            }
        }
        LlmToolResult toolResult = message.getToolResult();
        if (toolResult != null) {
            totalChars += textLength(toolResult.getText());
            totalChars += textLength(toolResult.getToolName());
            totalChars += textLength(toolResult.getToolCallId());
        }
        return totalChars;
    }

    private long textLength(String value) {
        return value == null ? 0L : value.length();
    }
}
