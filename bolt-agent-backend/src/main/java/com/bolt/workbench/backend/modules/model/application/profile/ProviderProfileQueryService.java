package com.bolt.workbench.backend.modules.model.application.profile;

import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 对外暴露 ProviderProfile 候选查询入口，统一处理 provider 兼容名与 system 兜底顺序。
 */
@Service
@RequiredArgsConstructor
public class ProviderProfileQueryService {

    private final ProviderApplicationService providerApplicationService;
    private final ProviderProfileRepository providerProfileRepository;

    /**
     * 按指定 scope 查询候选 profile，并在非 system 场景下自动追加 system 兜底。
     */
    public List<ProviderProfile> listCandidates(
            ProviderConfigScope scope,
            String scopeTargetId,
            String provider) {
        ProviderConfigScope resolvedScope = scope == null ? ProviderConfigScope.SYSTEM : scope;
        String canonicalProvider = providerApplicationService.requireProvider(provider).name();
        String normalizedScopeTargetId = normalizeScopeTargetId(resolvedScope, scopeTargetId);
        List<ProviderProfile> mergedProfiles = new ArrayList<>(
                providerProfileRepository.findActiveByScopeAndProvider(
                        resolvedScope,
                        normalizedScopeTargetId,
                        canonicalProvider));
        if (resolvedScope != ProviderConfigScope.SYSTEM) {
            mergedProfiles.addAll(providerProfileRepository.findActiveByScopeAndProvider(
                    ProviderConfigScope.SYSTEM,
                    null,
                    canonicalProvider));
        }
        return deduplicateByProfileId(mergedProfiles);
    }

    /**
     * system scope 不需要 targetId，其余作用域统一去空白，避免仓储查询出现伪差异。
     */
    private String normalizeScopeTargetId(ProviderConfigScope scope, String scopeTargetId) {
        if (scope == ProviderConfigScope.SYSTEM) {
            return null;
        }
        if (scopeTargetId == null || scopeTargetId.isBlank()) {
            return null;
        }
        return scopeTargetId.trim();
    }

    /**
     * 合并当前 scope 与 system fallback 时按 profileId 去重，保持前序优先。
     */
    private List<ProviderProfile> deduplicateByProfileId(List<ProviderProfile> profiles) {
        LinkedHashMap<String, ProviderProfile> profilesById = new LinkedHashMap<>();
        for (ProviderProfile profile : profiles) {
            if (profile == null || profile.getProfileId() == null || profile.getProfileId().getValue() == null) {
                continue;
            }
            profilesById.putIfAbsent(profile.getProfileId().getValue(), profile);
        }
        return List.copyOf(profilesById.values());
    }
}
