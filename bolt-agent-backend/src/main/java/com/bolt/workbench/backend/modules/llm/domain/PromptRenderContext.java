package com.bolt.workbench.backend.modules.llm.domain;

import java.util.Map;
import java.util.Set;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 渲染上下文，收口版本选择、渲染变量与运行链路元数据。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptRenderContext {
    private String traceId;
    private String runId;
    private String conversationId;
    private String contextSnapshotId;
    private String chatMode;
    private String provider;
    private String model;
    private String locale;
    private String environment;
    private Set<String> featureFlags;
    private Map<String, Object> variables;
    private Map<String, Object> metadata;
}
