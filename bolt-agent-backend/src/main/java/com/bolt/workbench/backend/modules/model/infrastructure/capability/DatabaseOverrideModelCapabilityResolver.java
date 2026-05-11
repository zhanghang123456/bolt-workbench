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
 * 读取管理员维护的能力 override，供组合解析链做最高优先级覆盖。
 */
@Component
@RequiredArgsConstructor
public class DatabaseOverrideModelCapabilityResolver implements ModelCapabilityResolver {

    private final ModelCapabilityRepository modelCapabilityRepository;

    /**
     * 优先按兼容名称候选集查询 override，避免 legacy provider 名在仓储侧查不到。
     */
    @Override
    public Optional<ModelCapabilityProfile> resolve(String provider, String model) {
        for (String candidate : ProviderNameAliases.candidateNames(provider)) {
            Optional<ModelCapabilityProfile> profile = modelCapabilityRepository.findActiveOverride(candidate, model)
                    .map(record -> sanitizeProfile(record.getProfile()));
            if (profile.isPresent()) {
                return profile;
            }
        }
        return Optional.empty();
    }

    /**
     * 汇总 provider 下的全部活动 override，供组合解析器构建候选模型集合。
     */
    @Override
    public List<ModelCapabilityProfile> listByProvider(String provider) {
        Map<String, ModelCapabilityProfile> profilesByModel = new LinkedHashMap<>();
        for (String candidate : ProviderNameAliases.candidateNames(provider)) {
            for (ModelCapabilityProfile profile : modelCapabilityRepository.findActiveOverridesByProvider(candidate).stream()
                    .map(record -> sanitizeProfile(record.getProfile()))
                    .toList()) {
                profilesByModel.putIfAbsent(profile.getModel(), profile);
            }
        }
        return new ArrayList<>(profilesByModel.values());
    }

    /**
     * 为 override 补齐来源与可信度，保证合并结果始终带有可解释元信息。
     */
    private ModelCapabilityProfile sanitizeProfile(ModelCapabilityProfile profile) {
        if (profile == null) {
            return null;
        }
        return profile.toBuilder()
                .provider(ProviderNameAliases.canonicalize(profile.getProvider()))
                .capabilitySource(profile.getCapabilitySource() == null ? ModelCapabilitySource.MANUAL_OVERRIDE : profile.getCapabilitySource())
                .capabilityConfidence(profile.getCapabilityConfidence() == null
                        ? CapabilityConfidence.VERIFIED
                        : profile.getCapabilityConfidence())
                .build();
    }
}
