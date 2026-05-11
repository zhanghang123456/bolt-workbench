package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelModality;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelTaskType;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 基于 provider 级声明和模型命名规则推导最小能力画像，作为未知静态事实时的保底来源。
 */
@Component
public class ProviderHeuristicModelCapabilityResolver implements ModelCapabilityResolver {

    private final ModelProviderRegistry modelProviderRegistry;

    public ProviderHeuristicModelCapabilityResolver(ModelProviderRegistry modelProviderRegistry) {
        this.modelProviderRegistry = modelProviderRegistry;
    }

    /**
     * 已知 provider 但缺少静态/动态事实时，返回可解释的启发式能力画像。
     */
    @Override
    public Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        return modelProviderRegistry.findByName(provider)
                .map(modelProvider -> buildProfile(modelProvider, model, findStaticModel(modelProvider, model).orElse(null)));
    }

    /**
     * 以 provider 的静态模型清单作为候选集合，为列表接口提供最小可用能力结果。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        return modelProviderRegistry.findByName(provider)
                .map(modelProvider -> modelProvider.staticModels().stream()
                        .map(modelInfo -> buildProfile(modelProvider, modelInfo.getName(), modelInfo))
                        .toList())
                .orElse(List.of());
    }

    /**
     * 组合 provider 能力和模型命名线索，推导 UNKNOWN 以上的最小能力信息。
     */
    private ModelCapabilityProfile buildProfile(ModelProvider provider, String model, ModelInfo modelInfo) {
        ProviderCapabilities capabilities = provider.capabilities();
        boolean embeddingModel = containsAny(model, "embedding", "embed");
        boolean rerankModel = containsAny(model, "rerank");
        boolean reasoningModel = containsAny(model, "o1", "o3", "o4", "reason");
        boolean visionModel = containsAny(model, "vision", "image", "gpt-4o", "gemini", "claude-3", "llava");
        boolean codingModel = containsAny(model, "code", "coder", "gpt-4.1", "gpt-4o", "claude-3-5-sonnet");

        Set<ModelTaskType> supportedTaskTypes = new LinkedHashSet<>();
        supportedTaskTypes.add(embeddingModel ? ModelTaskType.EMBEDDING : ModelTaskType.GENERAL);
        if (rerankModel) {
            supportedTaskTypes.add(ModelTaskType.RERANKING);
        }

        Set<ModelModality> inputModalities = new LinkedHashSet<>();
        inputModalities.add(ModelModality.TEXT);
        if (visionModel) {
            inputModalities.add(ModelModality.IMAGE);
        }

        return ModelCapabilityProfile.builder()
                .provider(provider.name())
                .model(model)
                .streaming(toSupport(capabilities.isSupportsStreaming()))
                .toolCalling(embeddingModel || rerankModel ? CapabilitySupport.UNSUPPORTED : toSupport(capabilities.isSupportsToolCalling()))
                .structuredOutput(embeddingModel || rerankModel
                        ? CapabilitySupport.UNSUPPORTED
                        : toSupport(capabilities.isOpenAiCompatible() || "OpenAI".equals(provider.name()) || "OpenRouter".equals(provider.name())))
                .jsonMode(embeddingModel || rerankModel
                        ? CapabilitySupport.UNSUPPORTED
                        : toSupport(capabilities.isOpenAiCompatible() || "OpenAI".equals(provider.name()) || "LMStudio".equals(provider.name())))
                .vision(visionModel ? CapabilitySupport.SUPPORTED : CapabilitySupport.UNKNOWN)
                .imageInput(visionModel ? CapabilitySupport.SUPPORTED : CapabilitySupport.UNKNOWN)
                .imageOutput(CapabilitySupport.UNKNOWN)
                .reasoning(reasoningModel ? CapabilitySupport.SUPPORTED : CapabilitySupport.UNKNOWN)
                .embeddings(embeddingModel ? CapabilitySupport.SUPPORTED : CapabilitySupport.UNKNOWN)
                .rerank(rerankModel ? CapabilitySupport.SUPPORTED : CapabilitySupport.UNKNOWN)
                .contextWindow(modelInfo == null ? null : modelInfo.getMaxTokenAllowed())
                .maxOutputTokens(modelInfo == null ? null : modelInfo.getMaxCompletionTokens())
                .codingCapability(CodingCapability.builder()
                        .recommended(codingModel)
                        .confidence(CapabilityConfidence.INFERRED)
                        .rationale(codingModel ? "根据模型命名与 provider 能力推断适合编码场景" : "缺少明确编码推荐事实")
                        .build())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.INFERRED)
                .capabilitySource(ModelCapabilitySource.PROVIDER_METADATA)
                .supportedTaskTypes(supportedTaskTypes)
                .inputModalities(inputModalities)
                .outputModality(ModelModality.TEXT)
                .build();
    }

    /**
     * 优先复用静态模型元数据中的 token 限制，避免启发式结果完全丢失数值事实。
     */
    private Optional<ModelInfo> findStaticModel(ModelProvider provider, String model) {
        return provider.staticModels().stream()
                .filter(item -> item.getName().equals(model))
                .findFirst();
    }

    /**
     * 把 provider 级布尔能力提升为枚举表达，保持与统一能力契约一致。
     */
    private CapabilitySupport toSupport(boolean supported) {
        return supported ? CapabilitySupport.SUPPORTED : CapabilitySupport.UNSUPPORTED;
    }

    /**
     * 使用忽略大小写的命名片段匹配启发式规则，减少 provider 命名风格差异带来的漏判。
     */
    private boolean containsAny(String model, String... segments) {
        if (model == null || model.isBlank()) {
            return false;
        }
        String lowerCaseModel = model.toLowerCase();
        for (String segment : segments) {
            if (lowerCaseModel.contains(segment.toLowerCase())) {
                return true;
            }
        }
        return false;
    }
}
