package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmPromptMessage {

    private LlmPromptRole role;
    private String content;
    private List<LlmToolCall> toolCalls;
    private LlmToolResult toolResult;

    public static LlmPromptMessage text(LlmPromptRole role, String content) {
        return LlmPromptMessage.builder()
                .role(role)
                .content(content)
                .build();
    }

    public static LlmPromptMessage assistantToolCalls(String content, List<LlmToolCall> toolCalls) {
        return LlmPromptMessage.builder()
                .role(LlmPromptRole.ASSISTANT)
                .content(content)
                .toolCalls(toolCalls == null ? List.of() : List.copyOf(toolCalls))
                .build();
    }

    public static LlmPromptMessage toolResult(LlmToolResult toolResult) {
        return LlmPromptMessage.builder()
                .role(LlmPromptRole.TOOL)
                .toolResult(toolResult)
                .build();
    }
}
