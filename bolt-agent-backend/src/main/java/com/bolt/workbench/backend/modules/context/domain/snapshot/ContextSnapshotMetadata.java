package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 汇总快照级别的计数、模板版本与耗时信息，避免把这些事实散落到通用 metadata。
 */
@Value
@Builder
public class ContextSnapshotMetadata {

    Integer totalFileCount;
    Integer candidateFileCount;
    Integer selectedFileCount;
    Integer includedFileCount;
    Integer ignoredFileCount;
    Integer lockedFileCount;
    Integer summaryCharCount;
    Integer contextCharCount;
    Integer estimatedInputTokens;
    String summaryPromptTemplateId;
    String summaryPromptTemplateVersion;
    String selectorPromptTemplateId;
    String selectorPromptTemplateVersion;
    String contextPolicyVersion;
    Long summaryLatencyMs;
    Long fileIndexLatencyMs;
    Long fileSelectionLatencyMs;
    Long renderLatencyMs;
    Long totalLatencyMs;
    @Builder.Default
    Map<String, Object> attributes = Map.of();
}
