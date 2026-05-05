package com.bolt.workbench.backend.modules.llm.domain;

import java.time.OffsetDateTime;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 场景绑定领域对象，用于按 provider/model/chatMode 等维度选择版本。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PromptBinding {
    private String id;
    private PromptTemplateId templateId;
    private String versionId;
    private String chatMode;
    private String providerPattern;
    private String modelPattern;
    private String locale;
    private String environment;
    private String featureFlag;
    private Integer priority;
    private Integer rolloutPercentage;
    private PromptBindingStatus status;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
}
