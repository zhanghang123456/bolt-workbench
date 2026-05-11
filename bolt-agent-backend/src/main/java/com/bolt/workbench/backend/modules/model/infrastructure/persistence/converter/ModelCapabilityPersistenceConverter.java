package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.support.PersistenceInfrastructureException;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityOverrideRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelModality;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentModelCapabilityOverridePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentModelCatalogPo;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 模型能力领域对象与持久化对象转换器，集中处理枚举与 JSON 数组映射。
 */
@Component
@RequiredArgsConstructor
public class ModelCapabilityPersistenceConverter {

    private static final TypeReference<Set<String>> STRING_SET_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper;

    /**
     * 将 catalog 领域记录转换为 PO，保持 domain 与数据库模型解耦。
     */
    public AgentModelCatalogPo toCatalogPo(ModelCapabilityCatalogRecord record) {
        ModelCapabilityProfile profile = requireProfile(record == null ? null : record.getProfile(), "catalog");
        return AgentModelCatalogPo.builder()
                .id(record.getId())
                .provider(profile.getProvider())
                .model(profile.getModel())
                .streaming(enumName(profile.getStreaming()))
                .toolCalling(enumName(profile.getToolCalling()))
                .structuredOutput(enumName(profile.getStructuredOutput()))
                .jsonMode(enumName(profile.getJsonMode()))
                .vision(enumName(profile.getVision()))
                .imageInput(enumName(profile.getImageInput()))
                .imageOutput(enumName(profile.getImageOutput()))
                .reasoning(enumName(profile.getReasoning()))
                .embeddings(enumName(profile.getEmbeddings()))
                .rerank(enumName(profile.getRerank()))
                .contextWindow(profile.getContextWindow())
                .maxOutputTokens(profile.getMaxOutputTokens())
                .codingRecommended(profile.getCodingCapability() == null ? null : profile.getCodingCapability().isRecommended())
                .codingConfidence(profile.getCodingCapability() == null
                        ? null
                        : enumName(profile.getCodingCapability().getConfidence()))
                .codingRationale(profile.getCodingCapability() == null ? null : profile.getCodingCapability().getRationale())
                .lifecycleStatus(enumName(profile.getLifecycleStatus()))
                .capabilityConfidence(enumName(profile.getCapabilityConfidence()))
                .capabilitySource(enumName(profile.getCapabilitySource()))
                .supportedTaskTypesJson(toJsonEnumSet(profile.getSupportedTaskTypes()))
                .inputModalitiesJson(toJsonEnumSet(profile.getInputModalities()))
                .outputModalitiesJson(toJsonEnumSet(profile.getOutputModalities()))
                .createdAt(record.getCreatedAt())
                .updatedAt(record.getUpdatedAt())
                .deletedAt(record.getDeletedAt())
                .build();
    }

    /**
     * 将 catalog PO 还原为领域记录，供上层仓储接口返回稳定对象。
     */
    public ModelCapabilityCatalogRecord toCatalogRecord(AgentModelCatalogPo po) {
        return ModelCapabilityCatalogRecord.builder()
                .id(po.getId())
                .profile(toProfile(
                        po.getProvider(),
                        po.getModel(),
                        po.getStreaming(),
                        po.getToolCalling(),
                        po.getStructuredOutput(),
                        po.getJsonMode(),
                        po.getVision(),
                        po.getImageInput(),
                        po.getImageOutput(),
                        po.getReasoning(),
                        po.getEmbeddings(),
                        po.getRerank(),
                        po.getContextWindow(),
                        po.getMaxOutputTokens(),
                        po.getCodingRecommended(),
                        po.getCodingConfidence(),
                        po.getCodingRationale(),
                        po.getLifecycleStatus(),
                        po.getCapabilityConfidence(),
                        po.getCapabilitySource(),
                        po.getSupportedTaskTypesJson(),
                        po.getInputModalitiesJson(),
                        po.getOutputModalitiesJson()))
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .deletedAt(po.getDeletedAt())
                .build();
    }

    /**
     * 将 override 领域记录转换为 PO，保留部分字段覆盖的空值语义。
     */
    public AgentModelCapabilityOverridePo toOverridePo(ModelCapabilityOverrideRecord record) {
        ModelCapabilityProfile profile = requireProfile(record == null ? null : record.getProfile(), "override");
        return AgentModelCapabilityOverridePo.builder()
                .id(record.getId())
                .provider(profile.getProvider())
                .model(profile.getModel())
                .streaming(enumName(profile.getStreaming()))
                .toolCalling(enumName(profile.getToolCalling()))
                .structuredOutput(enumName(profile.getStructuredOutput()))
                .jsonMode(enumName(profile.getJsonMode()))
                .vision(enumName(profile.getVision()))
                .imageInput(enumName(profile.getImageInput()))
                .imageOutput(enumName(profile.getImageOutput()))
                .reasoning(enumName(profile.getReasoning()))
                .embeddings(enumName(profile.getEmbeddings()))
                .rerank(enumName(profile.getRerank()))
                .contextWindow(profile.getContextWindow())
                .maxOutputTokens(profile.getMaxOutputTokens())
                .codingRecommended(profile.getCodingCapability() == null ? null : profile.getCodingCapability().isRecommended())
                .codingConfidence(profile.getCodingCapability() == null
                        ? null
                        : enumName(profile.getCodingCapability().getConfidence()))
                .codingRationale(profile.getCodingCapability() == null ? null : profile.getCodingCapability().getRationale())
                .lifecycleStatus(enumName(profile.getLifecycleStatus()))
                .capabilityConfidence(enumName(profile.getCapabilityConfidence()))
                .capabilitySource(enumName(profile.getCapabilitySource()))
                .supportedTaskTypesJson(toJsonEnumSet(profile.getSupportedTaskTypes()))
                .inputModalitiesJson(toJsonEnumSet(profile.getInputModalities()))
                .outputModalitiesJson(toJsonEnumSet(profile.getOutputModalities()))
                .createdAt(record.getCreatedAt())
                .updatedAt(record.getUpdatedAt())
                .deletedAt(record.getDeletedAt())
                .build();
    }

    /**
     * 将 override PO 还原为领域记录，确保仓储层不向外暴露 PO。
     */
    public ModelCapabilityOverrideRecord toOverrideRecord(AgentModelCapabilityOverridePo po) {
        return ModelCapabilityOverrideRecord.builder()
                .id(po.getId())
                .profile(toProfile(
                        po.getProvider(),
                        po.getModel(),
                        po.getStreaming(),
                        po.getToolCalling(),
                        po.getStructuredOutput(),
                        po.getJsonMode(),
                        po.getVision(),
                        po.getImageInput(),
                        po.getImageOutput(),
                        po.getReasoning(),
                        po.getEmbeddings(),
                        po.getRerank(),
                        po.getContextWindow(),
                        po.getMaxOutputTokens(),
                        po.getCodingRecommended(),
                        po.getCodingConfidence(),
                        po.getCodingRationale(),
                        po.getLifecycleStatus(),
                        po.getCapabilityConfidence(),
                        po.getCapabilitySource(),
                        po.getSupportedTaskTypesJson(),
                        po.getInputModalitiesJson(),
                        po.getOutputModalitiesJson()))
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .deletedAt(po.getDeletedAt())
                .build();
    }

    /**
     * 统一构建能力画像，保持 catalog 与 override 的字段映射一致。
     */
    private ModelCapabilityProfile toProfile(
            String provider,
            String model,
            String streaming,
            String toolCalling,
            String structuredOutput,
            String jsonMode,
            String vision,
            String imageInput,
            String imageOutput,
            String reasoning,
            String embeddings,
            String rerank,
            Integer contextWindow,
            Integer maxOutputTokens,
            Boolean codingRecommended,
            String codingConfidence,
            String codingRationale,
            String lifecycleStatus,
            String capabilityConfidence,
            String capabilitySource,
            String supportedTaskTypesJson,
            String inputModalitiesJson,
            String outputModalitiesJson) {
        return ModelCapabilityProfile.builder()
                .provider(provider)
                .model(model)
                .streaming(parseEnum(streaming, CapabilitySupport.class))
                .toolCalling(parseEnum(toolCalling, CapabilitySupport.class))
                .structuredOutput(parseEnum(structuredOutput, CapabilitySupport.class))
                .jsonMode(parseEnum(jsonMode, CapabilitySupport.class))
                .vision(parseEnum(vision, CapabilitySupport.class))
                .imageInput(parseEnum(imageInput, CapabilitySupport.class))
                .imageOutput(parseEnum(imageOutput, CapabilitySupport.class))
                .reasoning(parseEnum(reasoning, CapabilitySupport.class))
                .embeddings(parseEnum(embeddings, CapabilitySupport.class))
                .rerank(parseEnum(rerank, CapabilitySupport.class))
                .contextWindow(contextWindow)
                .maxOutputTokens(maxOutputTokens)
                .codingCapability(toCodingCapability(codingRecommended, codingConfidence, codingRationale))
                .lifecycleStatus(parseEnum(lifecycleStatus, ModelLifecycleStatus.class))
                .capabilityConfidence(parseEnum(capabilityConfidence, CapabilityConfidence.class))
                .capabilitySource(parseEnum(capabilitySource, ModelCapabilitySource.class))
                .supportedTaskTypes(toEnumSet(supportedTaskTypesJson, ModelTaskType.class))
                .inputModalities(toEnumSet(inputModalitiesJson, ModelModality.class))
                .outputModalities(toEnumSet(outputModalitiesJson, ModelModality.class))
                .build();
    }

    /**
     * 校验 profile 关键主键字段，避免把空 provider/model 写入事实表。
     */
    private ModelCapabilityProfile requireProfile(ModelCapabilityProfile profile, String recordType) {
        if (profile == null || profile.getProvider() == null || profile.getProvider().isBlank()
                || profile.getModel() == null || profile.getModel().isBlank()) {
            throw new IllegalArgumentException("Model capability " + recordType + " profile must contain provider and model");
        }
        return profile;
    }

    /**
     * 将编码建议拆成独立值对象，保留 null 表示“未覆盖”的语义。
     */
    private CodingCapability toCodingCapability(Boolean recommended, String confidence, String rationale) {
        if (recommended == null && confidence == null && rationale == null) {
            return null;
        }
        return CodingCapability.builder()
                .recommended(Boolean.TRUE.equals(recommended))
                .confidence(parseEnum(confidence, CapabilityConfidence.class))
                .rationale(rationale)
                .build();
    }

    /**
     * 将枚举集合序列化为 JSON 数组，避免在仓储层手写字符串拼装。
     */
    private String toJsonEnumSet(Set<? extends Enum<?>> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(values.stream().map(Enum::name).toList());
        } catch (JsonProcessingException ex) {
            throw new PersistenceInfrastructureException("Failed to serialize model capability enum set", ex);
        }
    }

    /**
     * 将 JSON 数组反序列化为枚举集合，保持领域对象消费强类型集合。
     */
    private <T extends Enum<T>> Set<T> toEnumSet(String raw, Class<T> enumType) {
        if (raw == null || raw.isBlank()) {
            return Set.of();
        }
        try {
            Set<String> values = objectMapper.readValue(raw, STRING_SET_TYPE);
            Set<T> result = new LinkedHashSet<>();
            for (String value : values) {
                result.add(Enum.valueOf(enumType, value));
            }
            return Set.copyOf(result);
        } catch (Exception ex) {
            throw new PersistenceInfrastructureException("Failed to parse model capability enum set", ex);
        }
    }

    /**
     * 统一解析枚举字段，保留 null 表示当前记录未声明该能力。
     */
    private <T extends Enum<T>> T parseEnum(String raw, Class<T> enumType) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(enumType, raw);
        } catch (IllegalArgumentException ex) {
            throw new PersistenceInfrastructureException("Failed to parse model capability enum", ex);
        }
    }

    /**
     * 统一读取枚举名称，避免每个字段重复判空。
     */
    private String enumName(Enum<?> value) {
        return value == null ? null : value.name();
    }
}
