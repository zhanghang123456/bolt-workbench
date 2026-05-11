package com.bolt.workbench.backend.modules.model.infrastructure.persistence.converter;

import com.bolt.workbench.backend.infrastructure.persistence.json.JsonColumnMapper;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderFallbackPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRetryPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderTimeoutPolicy;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderProfileCredentialPo;
import com.bolt.workbench.backend.modules.model.infrastructure.persistence.entity.AgentProviderProfilePo;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * ProviderProfile 与 PO/JSON 列之间的转换器，确保仓储层不直接拼装业务结构。
 */
@Component
@RequiredArgsConstructor
public class ProviderProfilePersistenceConverter {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };
    private static final Set<String> SENSITIVE_ATTRIBUTE_KEYS = Set.of(
            "apikey", "api_key", "token", "secret", "credential", "password");

    private final JsonColumnMapper jsonColumnMapper;
    private final ObjectMapper objectMapper;

    /**
     * 基于领域对象与审计字段构建 profile PO，统一处理 endpoint/策略 JSON 列。
     */
    public AgentProviderProfilePo toProfilePo(
            ProviderProfile profile,
            Long id,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            OffsetDateTime deletedAt) {
        ProviderEndpoint endpoint = profile.getEndpoint();
        return AgentProviderProfilePo.builder()
                .id(id)
                .profileKey(profile.getProfileId() == null ? null : profile.getProfileId().getValue())
                .profileName(profile.getProfileName())
                .provider(profile.getProvider())
                .scope(profile.getScope() == null ? null : profile.getScope().name())
                .scopeTargetId(profile.getScopeTargetId())
                .enabled(profile.isEnabled())
                .baseUrl(endpoint == null ? null : endpoint.getBaseUrl())
                .defaultModel(profile.getDefaultModel())
                .defaultHeadersJson(toJson(endpoint == null ? null : endpoint.getDefaultHeaders()))
                .localRuntime(endpoint == null ? null : endpoint.isLocalRuntime())
                .openaiCompatible(endpoint == null ? null : endpoint.isOpenAiCompatible())
                .timeoutPolicyJson(toJson(profile.getTimeoutPolicy()))
                .retryPolicyJson(toJson(profile.getRetryPolicy()))
                .fallbackPolicyJson(toJson(profile.getFallbackPolicy()))
                .allowDynamicModels(profile.getDynamicModelDiscoveryAllowed())
                .allowFallback(profile.getFallbackAllowed())
                .legacyProfile(profile.isLegacyProfile())
                .providerOptionsJson(toJson(profile.getProviderOptions()))
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .deletedAt(deletedAt)
                .build();
    }

    /**
     * 从 profile PO 与默认 credential PO 还原领域对象，保持上层不感知数据库形状。
     */
    public ProviderProfile toDomain(
            AgentProviderProfilePo profilePo,
            AgentProviderProfileCredentialPo credentialPo) {
        return ProviderProfile.builder()
                .profileId(ProviderProfileId.of(profilePo.getProfileKey()))
                .profileName(profilePo.getProfileName())
                .provider(profilePo.getProvider())
                .defaultModel(profilePo.getDefaultModel())
                .scope(readScope(profilePo.getScope()))
                .scopeTargetId(profilePo.getScopeTargetId())
                .enabled(Boolean.TRUE.equals(profilePo.getEnabled()))
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl(profilePo.getBaseUrl())
                        .defaultHeaders(readStringMap(profilePo.getDefaultHeadersJson()))
                        .localRuntime(Boolean.TRUE.equals(profilePo.getLocalRuntime()))
                        .openAiCompatible(Boolean.TRUE.equals(profilePo.getOpenaiCompatible()))
                        .build())
                .credentialRef(toCredentialRef(credentialPo))
                .timeoutPolicy(fromJson(profilePo.getTimeoutPolicyJson(), ProviderTimeoutPolicy.class))
                .retryPolicy(fromJson(profilePo.getRetryPolicyJson(), ProviderRetryPolicy.class))
                .fallbackPolicy(fromJson(profilePo.getFallbackPolicyJson(), ProviderFallbackPolicy.class))
                .dynamicModelDiscoveryAllowed(profilePo.getAllowDynamicModels())
                .fallbackAllowed(profilePo.getAllowFallback())
                .legacyProfile(Boolean.TRUE.equals(profilePo.getLegacyProfile()))
                .providerOptions(readMap(profilePo.getProviderOptionsJson()))
                .build();
    }

    /**
     * 基于默认 credential 引用构建关联 PO，仅保存安全摘要与引用信息。
     */
    public AgentProviderProfileCredentialPo toCredentialPo(
            Long id,
            Long profileId,
            ProviderCredentialRef credentialRef,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            OffsetDateTime deletedAt) {
        if (credentialRef == null) {
            return null;
        }
        return AgentProviderProfileCredentialPo.builder()
                .id(id)
                .profileId(profileId)
                .credentialRefId(credentialRef.getReferenceId())
                .credentialSource(credentialRef.getCredentialSource() == null
                        ? null
                        : credentialRef.getCredentialSource().name())
                .secretHint(credentialRef.getSecretHint())
                .managed(credentialRef.isManaged())
                .legacy(credentialRef.isLegacy())
                .defaultCredential(Boolean.TRUE)
                .attributesJson(toJson(sanitizeAttributes(credentialRef.getAttributes())))
                .createdAt(createdAt)
                .updatedAt(updatedAt)
                .deletedAt(deletedAt)
                .build();
    }

    /**
     * 把默认 credential 关联还原为安全可传播的领域引用，避免上层误接触明文。
     */
    public ProviderCredentialRef toCredentialRef(AgentProviderProfileCredentialPo credentialPo) {
        if (credentialPo == null) {
            return null;
        }
        return ProviderCredentialRef.builder()
                .referenceId(credentialPo.getCredentialRefId())
                .credentialSource(readCredentialSource(credentialPo.getCredentialSource()))
                .secretHint(credentialPo.getSecretHint())
                .managed(Boolean.TRUE.equals(credentialPo.getManaged()))
                .legacy(Boolean.TRUE.equals(credentialPo.getLegacy()))
                .attributes(readMap(credentialPo.getAttributesJson()))
                .build();
    }

    /**
     * 统一把策略对象或 Map 转为 JSONB 原始串，避免各字段重复写 Jackson 逻辑。
     */
    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Map<?, ?> map) {
            return jsonColumnMapper.toJson(castMap(map));
        }
        return jsonColumnMapper.toJson(objectMapper.convertValue(value, MAP_TYPE));
    }

    /**
     * 从 JSONB 原始串恢复结构化对象，供 timeout/retry/fallback 等策略字段复用。
     */
    private <T> T fromJson(String raw, Class<T> targetType) {
        Map<String, Object> value = readMap(raw);
        if (value.isEmpty()) {
            return null;
        }
        return objectMapper.convertValue(value, targetType);
    }

    /**
     * provider headers/options/attributes 统一按 Map 读取，避免 null 与空集合语义漂移。
     */
    private Map<String, Object> readMap(String raw) {
        return jsonColumnMapper.toMap(raw);
    }

    /**
     * endpoint headers 需要收敛为字符串键值，避免后续 HTTP 装配再次做类型判断。
     */
    private Map<String, String> readStringMap(String raw) {
        Map<String, Object> value = readMap(raw);
        if (value.isEmpty()) {
            return Map.of();
        }
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : value.entrySet()) {
            result.put(entry.getKey(), entry.getValue() == null ? null : String.valueOf(entry.getValue()));
        }
        return result;
    }

    /**
     * 关联表属性只允许保留非敏感摘要，避免把 secret 或 token 碎片落库。
     */
    private Map<String, Object> sanitizeAttributes(Map<String, Object> attributes) {
        if (attributes == null || attributes.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> sanitized = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : attributes.entrySet()) {
            String normalizedKey = entry.getKey() == null ? "" : entry.getKey().toLowerCase();
            if (SENSITIVE_ATTRIBUTE_KEYS.stream().anyMatch(normalizedKey::contains)) {
                continue;
            }
            sanitized.put(entry.getKey(), entry.getValue());
        }
        return sanitized;
    }

    /**
     * 统一解析 scope 文本，避免仓储层散落枚举判空逻辑。
     */
    private ProviderConfigScope readScope(String rawScope) {
        if (rawScope == null || rawScope.isBlank()) {
            return null;
        }
        return ProviderConfigScope.valueOf(rawScope);
    }

    /**
     * 统一解析 credential source 文本，便于默认关联表回填领域对象。
     */
    private CredentialSource readCredentialSource(String rawCredentialSource) {
        if (rawCredentialSource == null || rawCredentialSource.isBlank()) {
            return null;
        }
        return CredentialSource.valueOf(rawCredentialSource);
    }

    /**
     * 统一把未知泛型 Map 收敛为 JSON 列可接受的 String/Object 结构。
     */
    private Map<String, Object> castMap(Map<?, ?> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            result.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return result;
    }
}
