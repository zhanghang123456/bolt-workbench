package com.bolt.workbench.backend.modules.model.domain.provider;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.util.Map;

/**
 * 描述 Provider 运行时 endpoint 事实，不包含敏感 credential。
 */
@Value
@Builder(toBuilder = true)
public class ProviderEndpoint {

    String baseUrl;
    @Singular("defaultHeader")
    Map<String, String> defaultHeaders;
    boolean localRuntime;
    boolean openAiCompatible;

    /**
     * 供后续解析链快速判断 endpoint 是否显式配置，避免重复判空。
     */
    public boolean hasBaseUrl() {
        return baseUrl != null && !baseUrl.isBlank();
    }
}
