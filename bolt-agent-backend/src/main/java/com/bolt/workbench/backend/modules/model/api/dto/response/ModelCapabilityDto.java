package com.bolt.workbench.backend.modules.model.api.dto.response;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 以 additive 嵌套结构暴露能力画像，避免污染旧字段语义。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ModelCapabilityDto {

    private CapabilitySupport streaming;
    private CapabilitySupport toolCalling;
    private CapabilitySupport strictToolCalling;
    private CapabilitySupport toolCallStreaming;
    private CapabilitySupport jsonSchemaResponse;
    private CapabilitySupport structuredOutput;
    private CapabilitySupport jsonMode;
    private CapabilitySupport vision;
    private CapabilitySupport imageInput;
    private CapabilitySupport imageOutput;
    private CapabilitySupport reasoning;
    private CapabilitySupport embeddings;
    private CapabilitySupport rerank;
    private Integer contextWindow;
    private Integer maxOutputTokens;
    private Boolean codingRecommended;
    private ModelLifecycleStatus lifecycleStatus;
    private CapabilityConfidence capabilityConfidence;
    private ModelCapabilitySource capabilitySource;
}
