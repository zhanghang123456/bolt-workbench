package com.bolt.workbench.backend.modules.model.application.credential;

import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfileId;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import java.util.List;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * 对外暴露安全的解析结果，同时保留运行时 credential 供模型创建阶段短暂消费。
 */
@Value
@Builder(toBuilder = true)
public class ProviderCredentialResolutionResult {

    String provider;
    ProviderProfileId profileId;
    String baseUrl;
    Boolean enabled;
    ProviderCredentialRef credentialRef;
    ProviderRuntimeCredential runtimeCredential;
    CredentialSource credentialSource;
    ProviderResolutionTrace resolutionTrace;
    boolean resolved;
    boolean credentialOptional;
    boolean legacy;
    @Singular("warning")
    List<String> warnings;
    @Singular("rawSetting")
    Map<String, Object> rawSettings;

    /**
     * 判断结果里是否携带了可直接用于鉴权的 API Key，供兼容层桥接旧上下文时复用。
     */
    public boolean hasApiKey() {
        return runtimeCredential != null && runtimeCredential.hasApiKey();
    }
}
