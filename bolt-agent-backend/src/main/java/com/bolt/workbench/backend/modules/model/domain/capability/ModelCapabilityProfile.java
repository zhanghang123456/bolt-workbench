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
     * Native tool calling 灰度闸门：仅当 toolCalling 严格为 SUPPORTED 时才视为支持。
     * UNKNOWN / UNSUPPORTED / PARTIAL / EMULATED / null 一律视为不支持，避免未知被当作支持。
     */
    public static boolean isNativeToolCallingSupported(CapabilitySupport toolCalling) {
        return toolCalling == CapabilitySupport.SUPPORTED;
    }

    /**
     * 便捷重载：直接基于当前 profile 的 toolCalling 字段判定 native tool calling 闸门。
     */
    public boolean isNativeToolCallingSupported() {
        return isNativeToolCallingSupported(this.toolCalling);
    }
}
