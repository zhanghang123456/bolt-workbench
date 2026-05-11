package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 从候选集中选出最终 profile，显式 configKey 优先，其次复用 credential 阶段选中的 profileId。
 */
@Component
public class ProviderProfileSelector {

    /**
     * 解析顺序保持确定性，避免主服务再重复 profileId/configKey 的匹配细节。
     */
    public ProviderProfile select(
            ProviderConfigRefDto providerConfigRef,
            List<ProviderProfileCandidate> candidates,
            ProviderProfileId resolvedProfileId) {
        if (candidates == null || candidates.isEmpty()) {
            return null;
        }
        ProviderProfile byResolvedId = matchByProfileId(candidates, resolvedProfileId);
        if (byResolvedId != null) {
            return byResolvedId;
        }
        String requestedKey = providerConfigRef == null ? null : normalize(providerConfigRef.getConfigKey());
        if (requestedKey != null) {
            for (ProviderProfileCandidate candidate : candidates) {
                ProviderProfile profile = candidate == null ? null : candidate.getProfile();
                if (profile == null) {
                    continue;
                }
                String profileId = profile.getProfileId() == null ? null : normalize(profile.getProfileId().getValue());
                String profileName = normalize(profile.getProfileName());
                if (requestedKey.equalsIgnoreCase(profileId) || requestedKey.equalsIgnoreCase(profileName)) {
                    return profile;
                }
            }
        }
        return candidates.getFirst() == null ? null : candidates.getFirst().getProfile();
    }

    /**
     * runtime credential 阶段一旦已经选中 profileId，这里优先按该结果回查候选。
     */
    private ProviderProfile matchByProfileId(List<ProviderProfileCandidate> candidates, ProviderProfileId resolvedProfileId) {
        if (resolvedProfileId == null || resolvedProfileId.getValue() == null || resolvedProfileId.getValue().isBlank()) {
            return null;
        }
        String value = normalize(resolvedProfileId.getValue());
        for (ProviderProfileCandidate candidate : candidates) {
            ProviderProfile profile = candidate == null ? null : candidate.getProfile();
            if (profile != null
                    && profile.getProfileId() != null
                    && value.equalsIgnoreCase(normalize(profile.getProfileId().getValue()))) {
                return profile;
            }
        }
        return null;
    }

    /**
     * 统一裁剪 key 文本，避免 profileName/profileId 因空白差异造成伪未命中。
     */
    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
