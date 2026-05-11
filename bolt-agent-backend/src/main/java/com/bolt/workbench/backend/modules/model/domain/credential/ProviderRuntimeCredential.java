package com.bolt.workbench.backend.modules.model.domain.credential;

import com.fasterxml.jackson.annotation.JsonIgnoreType;
import lombok.Builder;
import lombok.Singular;
import lombok.ToString;
import lombok.Value;

import java.util.Map;

/**
 * 短生命周期运行时 credential，仅允许在模型创建附近短暂驻留，禁止持久化与对外序列化。
 */
@Value
@Builder(toBuilder = true)
@JsonIgnoreType
@ToString(onlyExplicitlyIncluded = true)
public class ProviderRuntimeCredential {

    @ToString.Include
    String provider;
    @ToString.Include
    CredentialSource source;
    @ToString.Include
    String credentialRefId;
    @ToString.Include
    String secretHint;
    String apiKey;
    @Singular("header")
    Map<String, String> authHeaders;
    @Singular("attribute")
    Map<String, String> attributes;

    /**
     * 返回是否携带可用 API Key，供后续模型工厂做最小前置校验。
     */
    public boolean hasApiKey() {
        return apiKey != null && !apiKey.isBlank();
    }
}
