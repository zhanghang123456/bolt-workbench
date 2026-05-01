package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmExecutionOptions {

    private Double temperature;
    private Integer maxTokens;
    private Integer maxCompletionTokens;
    private Boolean toolChoiceNone;
    private Boolean reasoningModel;
    private Boolean streamOutput;

    /**
     * 统一提供流式开关判定，减少应用层重复空值判断。
     */
    public boolean streamOutputEnabled() {
        return Boolean.TRUE.equals(streamOutput);
    }
}
