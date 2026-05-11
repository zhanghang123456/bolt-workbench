package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按固定优先级合并多来源能力画像，统一对外暴露单一解析入口。
 */
@Component
@RequiredArgsConstructor
public class CompositeModelCapabilityResolver implements ModelCapabilityResolver {

    private final DatabaseOverrideModelCapabilityResolver databaseOverrideResolver;
    private final StaticBuiltinModelCapabilityResolver staticBuiltinResolver;
    private final DynamicDiscoveredModelCapabilityResolver dynamicDiscoveredResolver;
    private final ProviderHeuristicModelCapabilityResolver providerHeuristicResolver;
    private final UnknownModelCapabilityResolver unknownResolver;

    /**
     * 以 Unknown 为底，再按启发式、动态、静态、DB override 逐层覆盖，确保优先级可读可测。
     */
    @Override
    public java.util.Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        ModelCapabilityProfile merged = unknownResolver.resolve(provider, model)
                .orElseGet(() -> ModelCapabilityProfile.unknown(provider, model));
        merged = merge(merged, providerHeuristicResolver.resolve(provider, model).orElse(null));
        merged = merge(merged, dynamicDiscoveredResolver.resolve(provider, model).orElse(null));
        merged = merge(merged, staticBuiltinResolver.resolve(provider, model).orElse(null));
        merged = merge(merged, databaseOverrideResolver.resolve(provider, model).orElse(null));
        return java.util.Optional.of(merged);
    }

    /**
     * 汇总各来源候选模型名后逐个走统一合并逻辑，保证列表和单查结果一致。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        Set<String> models = new LinkedHashSet<>();
        collectModels(models, databaseOverrideResolver.listByProvider(provider));
        collectModels(models, staticBuiltinResolver.listByProvider(provider));
        collectModels(models, dynamicDiscoveredResolver.listByProvider(provider));
        collectModels(models, providerHeuristicResolver.listByProvider(provider));
        return models.stream()
                .map(model -> resolve(provider, model).orElseThrow())
                .sorted(Comparator.comparing(ModelCapabilityProfile::getModel))
                .toList();
    }

    /**
     * 对字段逐项覆盖，保证 partial override 不会把下游来源已知字段清空。
     */
    private ModelCapabilityProfile merge(ModelCapabilityProfile lower, ModelCapabilityProfile higher) {
        if (higher == null) {
            return lower;
        }
        if (lower == null) {
            return higher;
        }

        return ModelCapabilityProfile.builder()
                .provider(prefer(higher.getProvider(), lower.getProvider()))
                .model(prefer(higher.getModel(), lower.getModel()))
                .streaming(prefer(higher.getStreaming(), lower.getStreaming()))
                .toolCalling(prefer(higher.getToolCalling(), lower.getToolCalling()))
                .structuredOutput(prefer(higher.getStructuredOutput(), lower.getStructuredOutput()))
                .jsonMode(prefer(higher.getJsonMode(), lower.getJsonMode()))
                .vision(prefer(higher.getVision(), lower.getVision()))
                .imageInput(prefer(higher.getImageInput(), lower.getImageInput()))
                .imageOutput(prefer(higher.getImageOutput(), lower.getImageOutput()))
                .reasoning(prefer(higher.getReasoning(), lower.getReasoning()))
                .embeddings(prefer(higher.getEmbeddings(), lower.getEmbeddings()))
                .rerank(prefer(higher.getRerank(), lower.getRerank()))
                .contextWindow(prefer(higher.getContextWindow(), lower.getContextWindow()))
                .maxOutputTokens(prefer(higher.getMaxOutputTokens(), lower.getMaxOutputTokens()))
                .codingCapability(mergeCodingCapability(lower.getCodingCapability(), higher.getCodingCapability()))
                .lifecycleStatus(mergeLifecycleStatus(lower.getLifecycleStatus(), higher.getLifecycleStatus()))
                .capabilityConfidence(mergeConfidence(lower.getCapabilityConfidence(), higher.getCapabilityConfidence()))
                .capabilitySource(prefer(higher.getCapabilitySource(), lower.getCapabilitySource()))
                .supportedTaskTypes(preferSet(higher.getSupportedTaskTypes(), lower.getSupportedTaskTypes()))
                .inputModalities(preferSet(higher.getInputModalities(), lower.getInputModalities()))
                .outputModalities(preferSet(higher.getOutputModalities(), lower.getOutputModalities()))
                .build();
    }

    /**
     * DB override 的 DISABLED 生命周期必须压过所有低优先级来源，其它状态按普通覆盖处理。
     */
    private ModelLifecycleStatus mergeLifecycleStatus(ModelLifecycleStatus lower, ModelLifecycleStatus higher) {
        if (higher == ModelLifecycleStatus.DISABLED) {
            return ModelLifecycleStatus.DISABLED;
        }
        return prefer(higher, lower);
    }

    /**
     * 可信度取最高优先级非空值，避免 lower source 的置信度覆盖显式 override。
     */
    private CapabilityConfidence mergeConfidence(CapabilityConfidence lower, CapabilityConfidence higher) {
        return prefer(higher, lower);
    }

    /**
     * 对编码能力做子字段合并，避免仅覆盖一部分时丢失既有理由或置信度。
     */
    private CodingCapability mergeCodingCapability(CodingCapability lower, CodingCapability higher) {
        if (higher == null) {
            return lower;
        }
        if (lower == null) {
            return higher;
        }
        return CodingCapability.builder()
                .recommended(higher.isRecommended())
                .confidence(prefer(higher.getConfidence(), lower.getConfidence()))
                .rationale(prefer(higher.getRationale(), lower.getRationale()))
                .build();
    }

    /**
     * 仅在高优先级集合存在内容时覆盖，空集合不用于清空低优先级来源。
     */
    private <T> Set<T> preferSet(Set<T> higher, Set<T> lower) {
        if (higher != null && !higher.isEmpty()) {
            return new LinkedHashSet<>(higher);
        }
        if (lower == null || lower.isEmpty()) {
            return Set.of();
        }
        return new LinkedHashSet<>(lower);
    }

    /**
     * 统一执行简单字段的非空优先选择，减少重复判断分支。
     */
    private <T> T prefer(T higher, T lower) {
        return higher != null ? higher : lower;
    }

    /**
     * 从候选画像中收集模型名，过滤空值避免后续统一合并出现无效条目。
     */
    private void collectModels(Set<String> models, List<ModelCapabilityProfile> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            return;
        }
        for (ModelCapabilityProfile profile : profiles) {
            if (profile != null && profile.getModel() != null && !profile.getModel().isBlank()) {
                models.add(profile.getModel());
            }
        }
    }
}
