package com.bolt.workbench.backend.modules.model.infrastructure.capability;

import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityRepository;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 读取项目内置 catalog 能力事实，作为静态模型能力的主要底座。
 */
@Component
@RequiredArgsConstructor
public class StaticBuiltinModelCapabilityResolver implements ModelCapabilityResolver {

    private final ModelCapabilityRepository modelCapabilityRepository;

    /**
     * 按兼容 provider 名查询静态 catalog，优先复用 T03 已固化的持久化事实。
     */
    @Override
    public Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        for (String candidate : ProviderNameAliases.candidateNames(provider)) {
            Optional<ModelCapabilityProfile> profile = modelCapabilityRepository.findActiveCatalog(candidate, model)
                    .map(record -> sanitizeProfile(record.getProfile()));
            if (profile.isPresent()) {
                return profile;
            }
        }
        return Optional.empty();
    }

    /**
     * 返回 provider 下全部静态 catalog，供批量能力列表与合并链复用。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        Map<String, ModelCapabilityProfile> profilesByModel = new LinkedHashMap<>();
        for (String candidate : ProviderNameAliases.candidateNames(provider)) {
            for (ModelCapabilityProfile profile : modelCapabilityRepository.findActiveCatalogsByProvider(candidate).stream()
                    .map(record -> sanitizeProfile(record.getProfile()))
                    .toList()) {
                profilesByModel.putIfAbsent(profile.getModel(), profile);
            }
        }
        return new ArrayList<>(profilesByModel.values());
    }

    /**
     * 为静态 catalog 补齐默认来源元信息，避免旧数据缺字段时丢失可解释性。
     */
    private ModelCapabilityProfile sanitizeProfile(ModelCapabilityProfile profile) {
        if (profile == null) {
            return null;
        }
        return profile.toBuilder()
                .provider(ProviderNameAliases.canonicalize(profile.getProvider()))
                .capabilitySource(profile.getCapabilitySource() == null ? ModelCapabilitySource.STATIC_CATALOG : profile.getCapabilitySource())
                .capabilityConfidence(profile.getCapabilityConfidence() == null
                        ? CapabilityConfidence.DECLARED
                        : profile.getCapabilityConfidence())
                .build();
    }
}
