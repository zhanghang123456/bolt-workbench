package com.bolt.workbench.backend.common.flag;

import com.bolt.workbench.backend.config.FeatureFlagConfig;
import org.springframework.stereotype.Component;

@Component
public class FeatureRoutePolicy {

    private final FeatureFlagConfig featureFlagConfig;

    public FeatureRoutePolicy(FeatureFlagConfig featureFlagConfig) {
        this.featureFlagConfig = featureFlagConfig;
    }

    public String getModels() {
        return featureFlagConfig.getRoutePolicy().getModels();
    }

    public String getLlmcall() {
        return featureFlagConfig.getRoutePolicy().getLlmcall();
    }

    public String getEnhancer() {
        return featureFlagConfig.getRoutePolicy().getEnhancer();
    }

    public String getChat() {
        return featureFlagConfig.getRoutePolicy().getChat();
    }

    public String getPromptAdmin() {
        return featureFlagConfig.getRoutePolicy().getPromptAdmin();
    }

    /**
     * ProjectAction v1 总开关：仅被 {@link FeatureFlagService} 调用，业务代码不得直接读。
     */
    public boolean isProjectActionEnabled() {
        return featureFlagConfig.getProjectAction().isEnabled();
    }

    /**
     * 是否解析 legacy {@code <boltArtifact>} 并生成 ProjectAction 事件。
     */
    public boolean isProjectActionLegacyNormalizeEnabled() {
        return featureFlagConfig.getProjectAction().getLegacyNormalize().isEnabled();
    }

    /**
     * 是否启用 ProjectAction repair / extraction。
     */
    public boolean isProjectActionRepairEnabled() {
        return featureFlagConfig.getProjectAction().getRepair().isEnabled();
    }

    /**
     * 是否启用 native tool calling 路径。
     */
    public boolean isProjectActionNativeToolsEnabled() {
        return featureFlagConfig.getProjectAction().getNativeTools().isEnabled();
    }
}
