package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

/**
 * 基于 T07 已落地的 profile 候选解析安全 credential 引用与 endpoint 事实，不接触明文 secret。
 */
@Component
public class ProviderProfileCredentialResolver {

    /**
     * 优先按显式 configKey 命中 profile，否则回退到候选列表首项，保持 scope 查询结果前序优先。
     */
    public Optional<ProviderProfileResolution> resolve(
            List<ProviderProfile> profileCandidates,
            ProviderConfigRefDto providerConfigRef) {
        if (profileCandidates == null || profileCandidates.isEmpty()) {
            return Optional.empty();
        }
        String requestedKey = providerConfigRef == null ? null : normalize(providerConfigRef.getConfigKey());
        if (requestedKey != null) {
            for (ProviderProfile candidate : profileCandidates) {
                if (matchesRequestedKey(candidate, requestedKey)) {
                    return Optional.of(toResolution(candidate, "matched-config-key"));
                }
            }
        }
        return Optional.of(toResolution(profileCandidates.get(0), requestedKey == null ? "first-candidate" : "fallback-first-candidate"));
    }

    /**
     * 把 profile 还原为仅含安全字段的解析快照，供统一编排服务合并。
     */
    private ProviderProfileResolution toResolution(ProviderProfile profile, String reason) {
        Map<String, Object> rawSettings = new LinkedHashMap<>();
        if (profile.getEndpoint() != null && profile.getEndpoint().hasBaseUrl()) {
            rawSettings.put("baseUrl", profile.getEndpoint().getBaseUrl());
        }
        rawSettings.put("enabled", profile.isEnabled());
        return ProviderProfileResolution.builder()
                .profile(profile)
                .baseUrl(profile.getEndpoint() == null ? null : profile.getEndpoint().getBaseUrl())
                .enabled(profile.isEnabled())
                .credentialRef(profile.getCredentialRef())
                .rawSettings(rawSettings)
                .reason(reason)
                .build();
    }

    /**
     * 兼容 profileId 与 profileName 两类引用形式，便于老请求先用 default 等短 key 过渡。
     */
    private boolean matchesRequestedKey(ProviderProfile candidate, String requestedKey) {
        String profileId = candidate.getProfileId() == null ? null : normalize(candidate.getProfileId().getValue());
        String profileName = normalize(candidate.getProfileName());
        return requestedKey.equalsIgnoreCase(profileId) || requestedKey.equalsIgnoreCase(profileName);
    }

    /**
     * 统一去空白处理，避免配置 key 因前后空格造成伪未命中。
     */
    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
