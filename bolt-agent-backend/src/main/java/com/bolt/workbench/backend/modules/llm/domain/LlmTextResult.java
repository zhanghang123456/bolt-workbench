package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.Map;

/**
 * 承载同步文本调用的领域结果，避免应用层直接依赖 LangChain4j response。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LlmTextResult {

    private String text;
    private String thinking;
    private String finishReason;
    private LlmUsage usage;
    private Map<String, Object> providerMetadata;
    private List<LlmToolCall> toolCalls;
}
