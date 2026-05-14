package com.bolt.workbench.backend.modules.model.domain.provider;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 后端 Provider 注册事实源条目，供 API 输出和目录发现策略共同消费。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProviderCatalogEntry {

    private String name;
    private String displayName;
    private boolean enabled;
    private boolean implemented;
    private boolean supportsDynamicModels;
    private ModelDiscoveryMode modelDiscoveryMode;
    private boolean credentialOptional;
    private boolean openAiCompatible;
    private boolean localRuntime;
    private String apiKeyLink;
    private String labelForGetApiKey;
    private String icon;
}
