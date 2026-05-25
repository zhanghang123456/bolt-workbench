package com.bolt.workbench.backend.modules.model.domain.capability;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.util.Set;

/**
 * 汇总单个模型的能力、来源与可信度，作为后续运行时校验的核心事实对象。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityProfile {

    String provider;
    String model;
    CapabilitySupport streaming;
    CapabilitySupport toolCalling;
    CapabilitySupport strictToolCalling;
    CapabilitySupport toolCallStreaming;
    CapabilitySupport jsonSchemaResponse;
    CapabilitySupport structuredOutput;
    CapabilitySupport jsonMode;
    CapabilitySupport vision;
    CapabilitySupport imageInput;
    CapabilitySupport imageOutput;
    CapabilitySupport reasoning;
    CapabilitySupport embeddings;
    CapabilitySupport rerank;
    Integer contextWindow;
    Integer maxOutputTokens;
    CodingCapability codingCapability;
    ModelLifecycleStatus lifecycleStatus;
    CapabilityConfidence capabilityConfidence;
    ModelCapabilitySource capabilitySource;
    @Singular("supportedTaskType")
    Set<ModelTaskType> supportedTaskTypes;
    @Singular("inputModality")
    Set<ModelModality> inputModalities;
    @Singular("outputModality")
    Set<ModelModality> outputModalities;

    /**
     * 创建可安全复用的未知能力画像，保留 UNKNOWN 与 UNSUPPORTED 的独立语义。
     */
    public static ModelCapabilityProfile unknown(String provider, String model) {
        return ModelCapabilityProfile.builder()
                .provider(provider)
                .model(model)
                .streaming(CapabilitySupport.UNKNOWN)
                .toolCalling(CapabilitySupport.UNKNOWN)
                .strictToolCalling(CapabilitySupport.UNKNOWN)
                .toolCallStreaming(CapabilitySupport.UNKNOWN)
                .jsonSchemaResponse(CapabilitySupport.UNKNOWN)
                .structuredOutput(CapabilitySupport.UNKNOWN)
                .jsonMode(CapabilitySupport.UNKNOWN)
                .vision(CapabilitySupport.UNKNOWN)
                .imageInput(CapabilitySupport.UNKNOWN)
                .imageOutput(CapabilitySupport.UNKNOWN)
                .reasoning(CapabilitySupport.UNKNOWN)
                .embeddings(CapabilitySupport.UNKNOWN)
                .rerank(CapabilitySupport.UNKNOWN)
                .codingCapability(CodingCapability.unknown())
                .lifecycleStatus(ModelLifecycleStatus.UNKNOWN)
                .capabilityConfidence(CapabilityConfidence.UNKNOWN)
                .capabilitySource(ModelCapabilitySource.UNKNOWN)
                .build();
    }

    /**
     * Native tool calling 诊断判定：只有 UNSUPPORTED/null 表示不可确认支持，UNKNOWN 不再阻断 build native 主路径。
     */
    public static boolean isNativeToolCallingSupported(CapabilitySupport toolCalling) {
        return toolCalling != null && toolCalling != CapabilitySupport.UNSUPPORTED;
    }

    /**
     * 便捷重载：直接基于当前 profile 的 toolCalling 字段输出诊断判定。
     */
    public boolean isNativeToolCallingSupported() {
        return isNativeToolCallingSupported(this.toolCalling);
    }

    /**
     * strict schema 只由 strictToolCalling=SUPPORTED 开启，未知/不支持时下发普通 schema 并保留 validator。
     */
    public boolean isStrictToolCallingSupported() {
        return strictToolCalling == CapabilitySupport.SUPPORTED;
    }
}
