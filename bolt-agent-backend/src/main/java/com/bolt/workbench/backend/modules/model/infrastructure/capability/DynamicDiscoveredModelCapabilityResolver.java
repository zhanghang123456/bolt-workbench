package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.infrastructure.persistence.time.DbTimeProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderModelCachePo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.mapper.AgentProviderModelCacheMapper;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.table.AgentProviderModelCacheTableDef;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mybatisflex.core.query.QueryWrapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 从本地动态模型缓存快照推导能力，严格避免能力查询时回源远端 provider。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DynamicDiscoveredModelCapabilityResolver implements ModelCapabilityResolver {

    private static final TypeReference<List<ModelInfo>> MODEL_LIST_TYPE = new TypeReference<>() { };

    private final AgentProviderModelCacheMapper providerModelCacheMapper;
    private final ObjectMapper objectMapper;
    private final DbTimeProvider dbTimeProvider;

    /**
     * 只读取未过期的本地缓存快照，并按模型名做一次去重匹配。
     */
    @Override
    public Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        return listByProvider(provider).stream()
                .filter(profile -> model != null && model.equals(profile.getModel()))
                .findFirst();
    }

    /**
     * 汇总 provider 的动态模型缓存记录，把多个 cache key 下的重复模型压平成单条事实。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        String canonicalProvider = ProviderNameAliases.canonicalize(provider);
        if (canonicalProvider == null || canonicalProvider.isBlank()) {
            return List.of();
        }

        Map<String, ModelCapabilityProfile> profilesByModel = new LinkedHashMap<>();
        for (AgentProviderModelCachePo cachePo : loadActiveCaches(canonicalProvider)) {
            for (ModelInfo modelInfo : readModels(cachePo)) {
                profilesByModel.putIfAbsent(modelInfo.getName(), toProfile(canonicalProvider, modelInfo));
            }
        }
        return new ArrayList<>(profilesByModel.values());
    }

    /**
     * 只加载当前仍有效的缓存行，避免过期动态模型污染能力解析结果。
     */
    private List<AgentProviderModelCachePo> loadActiveCaches(String provider) {
        try {
            OffsetDateTime now = dbTimeProvider.now();
            return providerModelCacheMapper.selectListByQuery(QueryWrapper.create()
                    .from(AgentProviderModelCacheTableDef.TABLE)
                    .where(AgentProviderModelCacheTableDef.PROVIDER + " = ?", provider)
                    .and("(" + AgentProviderModelCacheTableDef.EXPIRES_AT + " IS NULL OR "
                            + AgentProviderModelCacheTableDef.EXPIRES_AT + " > ?)", now)
                    .orderBy(AgentProviderModelCacheTableDef.UPDATED_AT + " DESC"));
        } catch (Exception exception) {
            log.warn("Failed to load dynamic model cache for capability resolving", exception);
            return List.of();
        }
    }

    /**
     * 解析缓存中的 models JSON，异常时降级为空列表而不阻断主链路。
     */
    private List<ModelInfo> readModels(AgentProviderModelCachePo cachePo) {
        if (cachePo == null || cachePo.getModelsJson() == null || cachePo.getModelsJson().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(cachePo.getModelsJson(), MODEL_LIST_TYPE);
        } catch (Exception exception) {
            log.warn("Failed to parse dynamic model cache payload for capability resolving", exception);
            return List.of();
        }
    }

    /**
     * 将动态模型元数据映射为能力画像，主要提供模型存在性与 token 上限等运行时事实。
     */
    private ModelCapabilityProfile toProfile(String provider, ModelInfo modelInfo) {
        return ModelCapabilityProfile.builder()
                .provider(modelInfo.getProvider() == null || modelInfo.getProvider().isBlank()
                        ? provider
                        : ProviderNameAliases.canonicalize(modelInfo.getProvider()))
                .model(modelInfo.getName())
                .contextWindow(modelInfo.getMaxTokenAllowed())
                .maxOutputTokens(modelInfo.getMaxCompletionTokens())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .capabilitySource(ModelCapabilitySource.RUNTIME_PROBE)
                .build();
    }
}
