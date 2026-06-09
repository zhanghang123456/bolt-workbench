package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmToolCall {

    private String toolCallId;
    private Integer toolCallIndex;
    private String toolName;
    private String argumentsJson;
}
