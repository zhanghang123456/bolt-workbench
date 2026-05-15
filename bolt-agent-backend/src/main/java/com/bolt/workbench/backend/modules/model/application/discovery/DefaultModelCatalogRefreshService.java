package com.bolt.workbench.backend.modules.model.application.discovery;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityCatalogRecord;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityRepository;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 默认 ModelCatalog 刷新服务：只 upsert 成功发现项，不做失败删除。
 */
@Service
@RequiredArgsConstructor
public class DefaultModelCatalogRefreshService implements ModelCatalogRefreshService {

    private final ModelCapabilityRepository modelCapabilityRepository;

    @Override
    public void refreshDiscoveredModels(String provider, List<ModelInfo> models) {
        if (provider == null || provider.isBlank() || models == null || models.isEmpty()) {
            return;
        }
        for (ModelInfo model : models) {
            if (model == null || model.getName() == null || model.getName().isBlank()) {
                continue;
            }
            modelCapabilityRepository.saveCatalog(ModelCapabilityCatalogRecord.builder()
                    .profile(toRuntimeProbeProfile(provider, model))
                    .build());
        }
    }

    /**
     * 动态发现只声明模型存在性与 token 上限，未知能力保持 UNKNOWN 由组合链继续兜底。
     */
    private ModelCapabilityProfile toRuntimeProbeProfile(String provider, ModelInfo model) {
        return ModelCapabilityProfile.builder()
                .provider(model.getProvider() == null || model.getProvider().isBlank() ? provider : model.getProvider())
                .model(model.getName())
                .contextWindow(model.getMaxTokenAllowed())
                .maxOutputTokens(model.getMaxCompletionTokens())
                .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                .capabilityConfidence(CapabilityConfidence.DECLARED)
                .capabilitySource(ModelCapabilitySource.RUNTIME_PROBE)
                .build();
    }
}
