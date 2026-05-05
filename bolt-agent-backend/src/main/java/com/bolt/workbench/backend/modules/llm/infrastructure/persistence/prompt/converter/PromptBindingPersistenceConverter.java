package com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.converter;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.infrastructure.persistence.prompt.entity.PromptBindingPo;
import org.springframework.stereotype.Component;

/**
 * PromptBinding 领域对象与 PO 转换器。
 */
@Component
public class PromptBindingPersistenceConverter {

    public PromptBindingPo toPo(PromptBinding binding) {
        return PromptBindingPo.builder()
                .id(parseLong(binding.getId()))
                .templateId(parseLong(binding.getTemplateId() == null ? null : binding.getTemplateId().value()))
                .versionId(parseLong(binding.getVersionId()))
                .chatMode(binding.getChatMode())
                .providerPattern(binding.getProviderPattern())
                .modelPattern(binding.getModelPattern())
                .locale(binding.getLocale())
                .environment(binding.getEnvironment())
                .featureFlag(binding.getFeatureFlag())
                .priority(binding.getPriority())
                .rolloutPercentage(binding.getRolloutPercentage())
                .status(binding.getStatus() == null ? null : binding.getStatus().name())
                .createdAt(binding.getCreatedAt())
                .updatedAt(binding.getUpdatedAt())
                .build();
    }

    public PromptBinding toDomain(PromptBindingPo po) {
        return PromptBinding.builder()
                .id(stringValue(po.getId()))
                .templateId(po.getTemplateId() == null ? null : PromptTemplateId.of(stringValue(po.getTemplateId())))
                .versionId(stringValue(po.getVersionId()))
                .chatMode(po.getChatMode())
                .providerPattern(po.getProviderPattern())
                .modelPattern(po.getModelPattern())
                .locale(po.getLocale())
                .environment(po.getEnvironment())
                .featureFlag(po.getFeatureFlag())
                .priority(po.getPriority())
                .rolloutPercentage(po.getRolloutPercentage())
                .status(enumValue(PromptBindingStatus.class, po.getStatus()))
                .createdAt(po.getCreatedAt())
                .updatedAt(po.getUpdatedAt())
                .build();
    }

    private Long parseLong(String value) {
        return value == null || value.isBlank() ? null : Long.parseLong(value);
    }

    private String stringValue(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    private <T extends Enum<T>> T enumValue(Class<T> enumType, String value) {
        return value == null || value.isBlank() ? null : Enum.valueOf(enumType, value);
    }
}
