package com.bolt.workbench.backend.modules.model.infrastructure.credential;

import com.bolt.workbench.backend.modules.model.domain.credential.ProviderCredentialRef;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import java.util.Map;
import lombok.Builder;
import lombok.Value;

/**
 * 表达 profile resolver 的单次命中结果，供统一编排服务合并到最终解析结果。
 */
@Value
@Builder(toBuilder = true)
public class ProviderProfileResolution {

    ProviderProfile profile;
    String baseUrl;
    Boolean enabled;
    ProviderCredentialRef credentialRef;
    Map<String, Object> rawSettings;
    String reason;
}
