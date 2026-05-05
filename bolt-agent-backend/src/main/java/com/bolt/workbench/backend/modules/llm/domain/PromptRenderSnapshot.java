package com.bolt.workbench.backend.modules.llm.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 渲染快照领域对象，默认不要求保存完整渲染明文。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptRenderSnapshot {
    private String id;
    private String runId;
    private String conversationId;
    private String contextSnapshotId;
    private String templateKey;
    private PromptTemplateType templateType;
    private PromptTemplateId templateId;
    private String versionId;
    private String versionName;
    private String provider;
    private String model;
    private String chatMode;
    private String contentHash;
    private String renderedContentHash;
    private Map<String, Object> variablesJson;
    private Map<String, Object> metadataJson;
    private String renderedContent;
    private OffsetDateTime createdAt;
}
