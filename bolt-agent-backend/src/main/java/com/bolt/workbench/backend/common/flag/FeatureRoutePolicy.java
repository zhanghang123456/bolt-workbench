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
}
