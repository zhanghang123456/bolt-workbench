package com.bolt.workbench.backend.modules.model.application.capability;

import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.capability.CompositeModelCapabilityResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 对外暴露统一模型能力查询入口，屏蔽多来源解析与 alias 兼容细节。
 */
@Service
@RequiredArgsConstructor
public class DefaultModelCapabilityApplicationService {

    private final ProviderApplicationService providerApplicationService;
    private final CompositeModelCapabilityResolver compositeModelCapabilityResolver;

    /**
     * 先按 provider registry 完成兼容名解析，再返回单模型合并后的最终能力画像。
     */
    public ModelCapabilityProfile getCapability(String provider, String model) {
        String resolvedProvider = providerApplicationService.requireProvider(provider).name();
        return compositeModelCapabilityResolver.resolve(resolvedProvider, model)
                .orElseGet(() -> ModelCapabilityProfile.unknown(resolvedProvider, model));
    }

    /**
     * 返回指定 provider 下可枚举模型的能力列表，供目录输出或后续能力校验复用。
     */
    public List<ModelCapabilityProfile> listCapabilities(String provider) {
        String resolvedProvider = providerApplicationService.requireProvider(provider).name();
        return compositeModelCapabilityResolver.listByProvider(resolvedProvider);
    }
}
