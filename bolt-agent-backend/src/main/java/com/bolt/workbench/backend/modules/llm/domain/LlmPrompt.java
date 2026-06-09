package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LlmPrompt {

    private String system;
    private List<LlmPromptMessage> messages;

    /**
     * 为当前阶段同步调用提供最小 prompt 结构，统一封装单条用户消息。
     */
    public static LlmPrompt singleUserMessage(String system, String message) {
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("LLM prompt message content must not be empty");
        }
        List<LlmPromptMessage> promptMessages = new ArrayList<>();
        promptMessages.add(LlmPromptMessage.text(LlmPromptRole.USER, message));
        return new LlmPrompt(system, promptMessages);
    }
}
