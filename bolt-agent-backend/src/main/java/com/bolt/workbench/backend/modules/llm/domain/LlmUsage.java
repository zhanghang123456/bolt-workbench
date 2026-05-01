package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LlmUsage {

    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;
}
