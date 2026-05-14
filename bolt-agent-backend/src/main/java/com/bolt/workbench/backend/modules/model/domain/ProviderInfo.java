package com.bolt.workbench.backend.modules.model.domain;

import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
public class ProviderInfo {

    private String name;
    private List<ModelInfo> staticModels;
    private String apiKeyLink;
    private String labelForGetApiKey;
    private String icon;
    private String displayName;
    private Boolean enabled;
    private Boolean implemented;
    private Boolean supportsDynamicModels;
    private ModelDiscoveryMode modelDiscoveryMode;
    private Boolean credentialOptional;
    private Boolean openAiCompatible;
    private Boolean localRuntime;

    /**
     * 兼容旧代码仍使用的最小 provider 信息构造。
     */
    public ProviderInfo(String name, List<ModelInfo> staticModels, String apiKeyLink, String labelForGetApiKey, String icon) {
        this(name, staticModels, apiKeyLink, labelForGetApiKey, icon,
                name, null, null, null, null, null, null, null);
    }

    /**
     * Provider 注册事实源的完整领域表示，字段均为 additive，不影响旧字段。
     */
    public ProviderInfo(
            String name,
            List<ModelInfo> staticModels,
            String apiKeyLink,
            String labelForGetApiKey,
            String icon,
            String displayName,
            Boolean enabled,
            Boolean implemented,
            Boolean supportsDynamicModels,
            ModelDiscoveryMode modelDiscoveryMode,
            Boolean credentialOptional,
            Boolean openAiCompatible,
            Boolean localRuntime) {
        this.name = name;
        this.staticModels = staticModels;
        this.apiKeyLink = apiKeyLink;
        this.labelForGetApiKey = labelForGetApiKey;
        this.icon = icon;
        this.displayName = displayName;
        this.enabled = enabled;
        this.implemented = implemented;
        this.supportsDynamicModels = supportsDynamicModels;
        this.modelDiscoveryMode = modelDiscoveryMode;
        this.credentialOptional = credentialOptional;
        this.openAiCompatible = openAiCompatible;
        this.localRuntime = localRuntime;
    }
}
