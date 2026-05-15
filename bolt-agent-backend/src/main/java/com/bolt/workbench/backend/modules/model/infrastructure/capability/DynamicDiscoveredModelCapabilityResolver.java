package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityRepository;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

/**
 * 从 ModelCatalog 的动态发现记录推导能力，严格避免能力查询时回源远端 provider。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DynamicDiscoveredModelCapabilityResolver implements ModelCapabilityResolver {

    private final ModelCapabilityRepository modelCapabilityRepository;

    /**
     * 只读取 catalog 中 RUNTIME_PROBE 事实，并按模型名做一次去重匹配。
     */
    @Override
    public Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        return listByProvider(provider).stream()
                .filter(profile -> model != null && model.equals(profile.getModel()))
                .findFirst();
    }

    /**
     * 汇总 provider 的动态发现 catalog 记录，把重复模型压平成单条事实。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        String canonicalProvider = ProviderNameAliases.canonicalize(provider);
        if (canonicalProvider == null || canonicalProvider.isBlank()) {
            return List.of();
        }

        Map<String, ModelCapabilityProfile> profilesByModel = new LinkedHashMap<>();
        for (ModelCapabilityCatalogRecord record : loadRuntimeProbeCatalogs(canonicalProvider)) {
            ModelCapabilityProfile profile = record.getProfile();
            if (profile != null && profile.getModel() != null && !profile.getModel().isBlank()) {
                profilesByModel.putIfAbsent(profile.getModel(), normalizeProvider(canonicalProvider, profile));
            }
        }
        return new ArrayList<>(profilesByModel.values());
    }

    /**
     * 只加载动态发现写入的 catalog 行，避免静态 catalog 污染动态来源优先级。
     */
    private List<ModelCapabilityCatalogRecord> loadRuntimeProbeCatalogs(String provider) {
        try {
            return modelCapabilityRepository.findActiveCatalogsByProvider(provider).stream()
                    .filter(record -> record.getProfile() != null)
                    .filter(record -> record.getProfile().getCapabilitySource() == ModelCapabilitySource.RUNTIME_PROBE)
                    .toList();
        } catch (Exception exception) {
            log.warn("Failed to load dynamic model catalog for capability resolving", exception);
            return List.of();
        }
    }

    /**
     * 将 provider 归一化写回 profile，避免别名命中后向上游暴露混合 provider 名称。
     */
    private ModelCapabilityProfile normalizeProvider(String provider, ModelCapabilityProfile profile) {
        return profile.toBuilder()
                .provider(provider)
                .build();
    }
}
