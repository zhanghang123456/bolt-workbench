package com.bolt.workbench.backend.modules.context.application.query;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 快照回放查询视图，表达回放诊断所需事实并屏蔽敏感正文。
 */
@Value
@Builder
public class ContextSnapshotView {
    Long snapshotId;
    String runId;
    String conversationId;
    Long requestMessageId;
    Long assistantMessageId;
    String provider;
    String model;
    String chatMode;
    String status;
    Boolean summaryStored;
    String summaryText;
    Boolean bufferTextStored;
    Boolean bufferReplayable;
    String bufferHash;
    Integer selectedFileCount;
    Integer includedFileCount;
    Integer truncatedFileCount;
    List<ContextSelectedFileView> files;
    Map<String, Object> usage;
    Map<String, Object> trace;
    List<String> warnings;
    List<String> errors;
    Map<String, Object> fingerprint;
    String summaryPromptTemplateId;
    String summaryPromptTemplateVersion;
    String selectorPromptTemplateId;
    String selectorPromptTemplateVersion;
    String contextPolicyVersion;
    OffsetDateTime createdAt;
}

