package com.bolt.workbench.backend.modules.model.infrastructure.cache;

import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import lombok.Builder;
import lombok.Value;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;

@Value
@Builder
public class DynamicModelCacheKey {

    String providerName;
    String baseUrlHash;
    String credentialHash;
    String profileScopeHash;

    public static DynamicModelCacheKey fromContext(ProviderCredentialContext context) {
        Map<String, Object> sortedSettings = new TreeMap<>();
        if (context.getRawSettings() != null) {
            sortedSettings.putAll(context.getRawSettings());
        }
        String sourceScope = "%s|%s|%s".formatted(
                context.getCredentialSource() == null ? CredentialSource.UNKNOWN : context.getCredentialSource(),
                context.getProviderProfileId(),
                context.getResolvedScope());
        return DynamicModelCacheKey.builder()
                .providerName(context.getProviderName())
                .baseUrlHash(hash(context.getBaseUrl()))
                // 将 API Key、来源与 settings 合并做不可逆摘要，避免临时 credential 与 profile/env 串缓存。
                .credentialHash(hash("%s|%s|%s".formatted(context.getApiKey(), sourceScope, sortedSettings)))
                .profileScopeHash(hash(sourceScope))
                .build();
    }

    private static String hash(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((value == null ? "" : value).getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (byte current : bytes) {
                builder.append(String.format("%02x", current));
            }
            return builder.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to hash cache key field", exception);
        }
    }
}
