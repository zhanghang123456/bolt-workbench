package com.bolt.workbench.backend.modules.model.application.provider;

import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderCatalogEntry;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Provider 注册事实源查询服务。
 */
@Service
@RequiredArgsConstructor
public class ProviderCatalogApplicationService {

    private final ModelProviderRegistry modelProviderRegistry;

    public List<ProviderCatalogEntry> listProviderCatalog() {
        return modelProviderRegistry.allProviders().stream()
                .map(this::toCatalogEntry)
                .toList();
    }

    public ProviderCatalogEntry toCatalogEntry(ModelProvider provider) {
        ProviderInfo info = provider.providerInfo();
        return ProviderCatalogEntry.builder()
                .name(provider.name())
                .displayName(info == null ? provider.name() : info.getDisplayName())
                .enabled(info == null || !Boolean.FALSE.equals(info.getEnabled()))
                .implemented(info == null || !Boolean.FALSE.equals(info.getImplemented()))
                .supportsDynamicModels(info != null && Boolean.TRUE.equals(info.getSupportsDynamicModels()))
                .modelDiscoveryMode(info == null ? null : info.getModelDiscoveryMode())
                .credentialOptional(info != null && Boolean.TRUE.equals(info.getCredentialOptional()))
                .openAiCompatible(info != null && Boolean.TRUE.equals(info.getOpenAiCompatible()))
                .localRuntime(info != null && Boolean.TRUE.equals(info.getLocalRuntime()))
                .apiKeyLink(info == null ? null : info.getApiKeyLink())
                .labelForGetApiKey(info == null ? null : info.getLabelForGetApiKey())
                .icon(info == null ? null : info.getIcon())
                .build();
    }
}
