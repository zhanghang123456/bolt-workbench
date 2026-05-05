package com.bolt.workbench.backend.modules.llm.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 模板版本领域对象，只描述业务字段，不绑定任何持久化注解。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptTemplateVersion {
    private String id;
    private PromptTemplateId templateId;
    private Integer versionNo;
    private String versionName;
    private String content;
    private PromptRendererType rendererType;
    private Map<String, Object> variableSchema;
    private Map<String, Object> outputContract;
    private String contentHash;
    private PromptVersionStatus status;
    private String changeNote;
    private String createdBy;
    private OffsetDateTime createdAt;
    private OffsetDateTime publishedAt;
    private OffsetDateTime archivedAt;
}
