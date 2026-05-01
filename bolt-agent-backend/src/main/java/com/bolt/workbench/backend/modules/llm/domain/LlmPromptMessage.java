package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LlmPromptMessage {

    private LlmPromptRole role;
    private String content;
}
