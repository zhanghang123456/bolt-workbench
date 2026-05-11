package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * 提供永不返回 null 的未知能力兜底，确保上层不必分支处理空画像。
 */
@Component
public class UnknownModelCapabilityResolver implements ModelCapabilityResolver {

    /**
     * 未命中任何来源时返回 UNKNOWN 画像，保留 provider/model 标识供上层追踪。
     */
    @Override
    public Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        return Optional.of(ModelCapabilityProfile.unknown(ProviderNameAliases.canonicalize(provider), model));
    }

    /**
     * Unknown 来源不主动产出候选模型列表，避免污染批量查询结果。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        return List.of();
    }
}
