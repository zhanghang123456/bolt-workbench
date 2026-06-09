package com.bolt.workbench.backend.modules.model.application.credential;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.NoArgsConstructor;
import lombok.Value;

/**
 * 统一封装 credential 解析所需输入，方便 T09 直接复用而不再拼接零散参数。
 */
@Value
@Builder(toBuilder = true)
@NoArgsConstructor(force = true)
@AllArgsConstructor
public class ProviderCredentialResolutionCommand {

    String provider;
    RequestContext requestContext;
    ProviderRuntimeConfig runtimeConfig;
}
