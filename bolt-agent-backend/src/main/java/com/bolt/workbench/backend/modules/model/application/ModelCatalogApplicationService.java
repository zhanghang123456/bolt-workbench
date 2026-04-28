package com.bolt.workbench.backend.modules.model.application;

import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelListResult;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCache;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCacheKey;
import com.bolt.workbench.backend.modules.model.infrastructure.cache.DynamicModelCachePolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class ModelCatalogApplicationService {

    private final ProviderApplicationService providerApplicationService;
    private final DynamicModelCache dynamicModelCache;
    private final DynamicModelCachePolicy dynamicModelCachePolicy;

    public ModelListResult getAllModels(ModelCatalogQuery query) {
        Map<String, ProviderSettingDto> providerSettings = providerApplicationService.resolveProviderSettings(query.getRequestContext());
        List<ModelProvider> allProviders = providerApplicationService.allProviders();

        List<ModelInfo> staticModels = allProviders.stream()
                .filter(provider -> isEnabled(provider, providerSettings))
                .flatMap(provider -> provider.staticModels().stream())
                .sorted(Comparator.comparing(ModelInfo::getName))
                .toList();

        return new ModelListResult(
                staticModels,
                providerApplicationService.allProviderInfos(),
                providerApplicationService.defaultProviderInfo());
    }

    public ModelListResult getModelsByProvider(String providerName, ModelCatalogQuery query) {
        ModelProvider provider = providerApplicationService.requireProvider(providerName);
        List<ModelInfo> staticModels = new ArrayList<>(provider.staticModels());
        List<ModelInfo> dynamicModels = List.of();

        if (provider instanceof DynamicModelProvider dynamicModelProvider) {
            ProviderCredentialContext context = providerApplicationService.resolveCredentialContext(
                    provider.name(),
                    query.getRequestContext(),
                    Map.of());
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);

            if (query.isForceRefresh()) {
                dynamicModelCache.evict(cacheKey);
            }

            dynamicModels = dynamicModelCache.get(cacheKey).orElseGet(() -> fetchAndCache(dynamicModelProvider, context));
        }

        List<ModelInfo> modelList = mergePreferDynamic(dynamicModels, staticModels).stream()
                .sorted(Comparator.comparing(ModelInfo::getName))
                .toList();

        return new ModelListResult(
                modelList,
                providerApplicationService.allProviderInfos(),
                providerApplicationService.defaultProviderInfo());
    }

    private List<ModelInfo> fetchAndCache(DynamicModelProvider provider, ProviderCredentialContext context) {
        try {
            List<ModelInfo> dynamicModels = provider.fetchDynamicModels(context, false);
            DynamicModelCacheKey cacheKey = DynamicModelCacheKey.fromContext(context);
            dynamicModelCache.put(cacheKey, dynamicModels, dynamicModelCachePolicy.ttlFor(provider));
            return dynamicModels;
        } catch (Exception exception) {
            return List.of();
        }
    }

    private boolean isEnabled(ModelProvider provider, Map<String, ProviderSettingDto> providerSettings) {
        if (providerSettings == null || providerSettings.isEmpty()) {
            return true;
        }
        ProviderSettingDto setting = providerSettings.get(provider.name());
        return setting != null && Boolean.TRUE.equals(setting.getEnabled());
    }

    private List<ModelInfo> mergePreferDynamic(List<ModelInfo> dynamicModels, List<ModelInfo> staticModels) {
        Map<String, ModelInfo> merged = new LinkedHashMap<>();
        for (ModelInfo dynamicModel : dynamicModels) {
            merged.put(dynamicModel.getProvider() + ":" + dynamicModel.getName(), dynamicModel);
        }
        for (ModelInfo staticModel : staticModels) {
            merged.putIfAbsent(staticModel.getProvider() + ":" + staticModel.getName(), staticModel);
        }
        return List.copyOf(merged.values());
    }
}
